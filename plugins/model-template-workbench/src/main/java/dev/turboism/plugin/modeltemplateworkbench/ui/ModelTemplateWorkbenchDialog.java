package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState;
import dev.turboism.plugin.modeltemplateworkbench.domain.MergeOptionsConfig;
import dev.turboism.plugin.modeltemplateworkbench.domain.TemplateWorkbenchErrorFormatter;
import dev.turboism.plugin.modeltemplateworkbench.ui.TemplateFormDialogs.TemplateMetadataInput;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyResult;
import dev.turboism.sdk.cubism.template.ModelTemplateService.CreateRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ImportRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.PreviewRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.Scope;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateCatalog;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplatePreview;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.WindowConstants;

/**
 * Purely event-driven, non-modal Swing/FlatLaf Model Template Workbench dialog created through
 * {@link TurboismWindowFactory#dialog}.
 */
public final class ModelTemplateWorkbenchDialog {

    private static final String CARD_FULL = "full";
    private static final String CARD_LEGACY = "legacy";
    private static final String ESCAPE_ACTION_KEY = "closeModelTemplateWorkbenchDialog";
    private static final int MAX_IMPORT_BYTES = 128 * 1024 * 1024;
    private static final String IMPORT_FILE_REQUEST_ID = "model-template-workbench.import-cmo3";
    private static final String LEGACY_FILE_REQUEST_ID = "model-template-workbench.legacy-apply-cmo3";

    private final JDialog dialog;
    private final Function<String, String> text;
    private final Supplier<ModelTemplateService> templateServiceResolver;
    private final Supplier<UserFileAccessService> userFileServiceResolver;
    private final Supplier<EditorCommandService> editorCommandServiceResolver;
    private final UiScheduler uiScheduler;
    private final BooleanSupplier generationActive;
    private final PluginLogger logger;

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardContainer = new JPanel(cardLayout);
    private final TemplateCatalogPanel catalogPanel;
    private final MappingPreviewPanel mappingPreviewPanel;
    private final MergeStrategyPanel mergeStrategyPanel;
    private final LegacyFallbackPanel legacyFallbackPanel;

    private final JButton createButton;
    private final JButton importButton;
    private final JButton deleteButton;
    private final JButton refreshCatalogButton;
    private final JButton applyButton;
    private final JLabel resultStatusLabel = new JLabel();

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "model-template-workbench-worker");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicLong catalogGeneration = new AtomicLong();
    private final AtomicLong previewGeneration = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicInteger pendingAsyncTasks = new AtomicInteger(0);
    private final Object mutationLock = new Object();
    private final Map<ModelTemplateLifecycleEvent.Operation, Integer> inFlightSelfMutations =
            new EnumMap<>(ModelTemplateLifecycleEvent.Operation.class);
    private final Map<ModelTemplateLifecycleEvent.Operation, Integer> consumedInFlightSelfEvents =
            new EnumMap<>(ModelTemplateLifecycleEvent.Operation.class);
    private final List<PendingSelfMutation> pendingSelfMutations = new ArrayList<>();

    private boolean legacyFallbackActive;

    private ModelTemplateWorkbenchDialog(
            final JDialog dialog,
            final Function<String, String> text,
            final Supplier<ModelTemplateService> templateServiceResolver,
            final Supplier<UserFileAccessService> userFileServiceResolver,
            final Supplier<EditorCommandService> editorCommandServiceResolver,
            final UiScheduler uiScheduler,
            final BooleanSupplier generationActive,
            final PluginLogger logger,
            final Runnable onClosed) {
        this.dialog = Objects.requireNonNull(dialog, "dialog");
        this.text = Objects.requireNonNull(text, "text");
        this.templateServiceResolver = Objects.requireNonNull(templateServiceResolver, "templateServiceResolver");
        this.userFileServiceResolver = Objects.requireNonNull(userFileServiceResolver, "userFileServiceResolver");
        this.editorCommandServiceResolver =
                Objects.requireNonNull(editorCommandServiceResolver, "editorCommandServiceResolver");
        this.uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
        this.generationActive = Objects.requireNonNull(generationActive, "generationActive");
        this.logger = logger;

        this.catalogPanel = new TemplateCatalogPanel(text, this::onTemplateSelected);
        this.mappingPreviewPanel = new MappingPreviewPanel(text, this::refreshSelectedPreview);
        this.mergeStrategyPanel = new MergeStrategyPanel(text);
        this.legacyFallbackPanel = new LegacyFallbackPanel(text, this::triggerLegacyFileApply, this::refreshCatalog);

        this.createButton = new JButton(text.apply("toolbar.button.create"));
        this.createButton.addActionListener(e -> promptAndCreateTemplate());

        this.importButton = new JButton(text.apply("toolbar.button.import"));
        this.importButton.addActionListener(e -> promptAndImportTemplate());

        this.deleteButton = new JButton(text.apply("toolbar.button.delete"));
        this.deleteButton.addActionListener(e -> confirmAndDeleteSelected());

        this.refreshCatalogButton = new JButton(text.apply("toolbar.button.refresh"));
        this.refreshCatalogButton.addActionListener(e -> refreshCatalog());

        this.applyButton = new JButton(text.apply("apply.button.apply"));
        this.applyButton.addActionListener(e -> triggerApply());

        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                closeAndCancelWork();
                if (onClosed != null) {
                    onClosed.run();
                }
            }
        });

        buildLayout();
        SwingDialogShortcuts.installEscapeToDispose(dialog, ESCAPE_ACTION_KEY, dialog::dispose);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(920, 620));
        dialog.setSize(new Dimension(1040, 720));
        dialog.setLocationRelativeTo(null);

        refreshCatalog();
    }

    /**
     * Constructs a non-modal workbench dialog using {@link TurboismWindowFactory#dialog}, returning
     * empty in headless mode.
     *
     * @param text localization function
     * @param templateServiceResolver supplier resolving {@link ModelTemplateService}
     * @param userFileServiceResolver supplier resolving {@link UserFileAccessService}
     * @param editorCommandServiceResolver supplier resolving {@link EditorCommandService}
     * @param uiScheduler UI scheduler for dispatching asynchronous callbacks onto EDT
     * @param generationActive predicate returning {@code true} while the owning enable generation is active
     * @param logger optional plugin logger
     * @param onClosed callback invoked when the dialog closes
     * @return created dialog wrapper, or empty when running headlessly
     */
    public static Optional<ModelTemplateWorkbenchDialog> create(
            final Function<String, String> text,
            final Supplier<ModelTemplateService> templateServiceResolver,
            final Supplier<UserFileAccessService> userFileServiceResolver,
            final Supplier<EditorCommandService> editorCommandServiceResolver,
            final UiScheduler uiScheduler,
            final BooleanSupplier generationActive,
            final PluginLogger logger,
            final Runnable onClosed) {
        if (GraphicsEnvironment.isHeadless()) {
            return Optional.empty();
        }
        final JDialog rawDialog = TurboismWindowFactory.dialog(null, text.apply("workbench.dialog.title"), false);
        if (rawDialog == null) {
            return Optional.empty();
        }
        return Optional.of(new ModelTemplateWorkbenchDialog(
                rawDialog,
                text,
                templateServiceResolver,
                userFileServiceResolver,
                editorCommandServiceResolver,
                uiScheduler,
                generationActive,
                logger,
                onClosed));
    }

    /**
     * Returns the underlying Swing {@link JDialog}.
     *
     * @return backing dialog
     */
    public JDialog dialog() {
        return dialog;
    }

    /**
     * Shows the non-modal workbench dialog.
     */
    public void showDialog() {
        dialog.setVisible(true);
    }

    /**
     * Brings the dialog to the front and requests focus.
     */
    public void bringToFront() {
        dialog.toFront();
        dialog.requestFocus();
    }

    /**
     * Reports whether the backing Swing dialog is currently displayable.
     *
     * @return {@code true} if displayable
     */
    public boolean isDisplayable() {
        return dialog.isDisplayable();
    }

    /**
     * Disposes the backing Swing dialog and cancels all in-flight asynchronous work.
     */
    public void dispose() {
        closeAndCancelWork();
        dialog.dispose();
    }

    /**
     * Returns whether any background catalog, preview, create, or import task is currently in flight.
     *
     * @return {@code true} when async work is pending
     */
    public boolean hasPendingAsyncWorkForTest() {
        return pendingAsyncTasks.get() > 0;
    }

    /**
     * Enqueues a no-op barrier on the dialog's background worker and returns a future that completes
     * once all previously submitted worker tasks have finished executing.
     *
     * @return future completing after prior worker tasks finish
     */
    public CompletableFuture<Void> drainWorkerForTest() {
        final CompletableFuture<Void> barrier = new CompletableFuture<>();
        if (closed.get() || worker.isShutdown()) {
            barrier.complete(null);
            return barrier;
        }
        try {
            worker.execute(() -> barrier.complete(null));
        } catch (final RejectedExecutionException ignored) {
            barrier.complete(null);
        }
        return barrier;
    }

    /**
     * Returns whether the Cubism 5.0 compatibility fallback card is currently active.
     *
     * @return {@code true} when in 5.0 fallback mode
     */
    public boolean isLegacyFallbackActive() {
        return legacyFallbackActive;
    }

    /**
     * Returns the left-hand template catalog panel.
     *
     * @return catalog panel
     */
    public TemplateCatalogPanel catalogPanel() {
        return catalogPanel;
    }

    /**
     * Returns the dry-run ArtMesh mapping preview panel.
     *
     * @return mapping preview panel
     */
    public MappingPreviewPanel mappingPreviewPanel() {
        return mappingPreviewPanel;
    }

    /**
     * Returns the merge strategy configuration panel.
     *
     * @return merge strategy panel
     */
    public MergeStrategyPanel mergeStrategyPanel() {
        return mergeStrategyPanel;
    }

    /**
     * Returns the Cubism 5.0 compatibility fallback panel.
     *
     * @return legacy fallback panel
     */
    public LegacyFallbackPanel legacyFallbackPanel() {
        return legacyFallbackPanel;
    }

    /**
     * Returns whether the Delete button is currently enabled.
     *
     * @return {@code true} if delete is enabled
     */
    public boolean isDeleteButtonEnabled() {
        return deleteButton.isEnabled();
    }

    /**
     * Returns the current Delete button tooltip text.
     *
     * @return tooltip text
     */
    public String deleteButtonTooltip() {
        return deleteButton.getToolTipText();
    }

    /**
     * Returns the bottom result status text.
     *
     * @return result status text
     */
    public String resultStatusText() {
        return resultStatusLabel.getText();
    }

    /**
     * Reloads the template catalog asynchronously from {@link ModelTemplateService#list()} and
     * switches to the Cubism 5.0 compatibility fallback view if the service is unavailable.
     */
    public void refreshCatalog() {
        refreshCatalog(null);
    }

    /**
     * Handles a settled {@link ModelTemplateLifecycleEvent.After} event, coalescing duplicate
     * catalog refreshes for mutations initiated by this dialog while refreshing immediately for
     * external template changes.
     *
     * @param operation settled template lifecycle operation
     * @param templateId affected template identifier, if any
     */
    public void onModelTemplateLifecycleAfter(
            final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        if (operation == null) {
            return;
        }
        final boolean catalogMutated =
                switch (operation) {
                    case CREATE, IMPORT, DELETE -> true;
                    case APPLY, APPLY_FILE -> false;
                };
        if (!catalogMutated) {
            markPreviewStale();
            return;
        }
        if (consumeSelfMutationEvent(operation, templateId)) {
            return;
        }
        refreshCatalog();
    }

    private void refreshCatalog(final String preferredSelectionId) {
        final long gen = catalogGeneration.incrementAndGet();
        previewGeneration.incrementAndGet();
        submitAsyncTask(() -> {
            if (catalogGeneration.get() != gen) {
                return;
            }
            try {
                final ModelTemplateService service = templateServiceResolver.get();
                final TemplateCatalog catalog =
                        service == null ? ModelTemplateService.unavailable().list() : service.list();
                if (catalogGeneration.get() != gen) {
                    return;
                }
                dispatchAsyncResult(() -> {
                    if (catalogGeneration.get() != gen) {
                        return;
                    }
                    if (!catalog.available()) {
                        switchToLegacyFallback();
                        return;
                    }
                    switchToFullWorkbench();
                    final String previousId = catalogPanel
                            .selectedTemplate()
                            .map(TemplateEntry::id)
                            .orElse(null);
                    catalogPanel.setEntries(catalog.templates());
                    final String afterEntriesId = catalogPanel
                            .selectedTemplate()
                            .map(TemplateEntry::id)
                            .orElse(null);
                    boolean selectionChangedByCatalogUpdate = !Objects.equals(previousId, afterEntriesId);
                    if (preferredSelectionId != null && !Objects.equals(afterEntriesId, preferredSelectionId)) {
                        catalogPanel.selectTemplateById(preferredSelectionId);
                        final String afterPreferredId = catalogPanel
                                .selectedTemplate()
                                .map(TemplateEntry::id)
                                .orElse(null);
                        if (!Objects.equals(afterEntriesId, afterPreferredId)) {
                            selectionChangedByCatalogUpdate = true;
                        }
                    }
                    final Optional<TemplateEntry> current = catalogPanel.selectedTemplate();
                    updateDeleteButtonState(current.orElse(null));
                    if (current.isPresent()) {
                        if (!selectionChangedByCatalogUpdate) {
                            refreshPreviewFor(current.get());
                        }
                    } else {
                        mappingPreviewPanel.clearPreview(text.apply("mapping.placeholder.emptyCatalog"));
                        applyButton.setEnabled(false);
                    }
                });
            } catch (final UnsupportedOperationException ex) {
                if (catalogGeneration.get() != gen) {
                    return;
                }
                dispatchAsyncResult(() -> {
                    if (catalogGeneration.get() == gen) {
                        switchToLegacyFallback();
                    }
                });
            } catch (final RuntimeException ex) {
                if (catalogGeneration.get() != gen) {
                    return;
                }
                final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
                dispatchAsyncResult(() -> {
                    if (catalogGeneration.get() == gen) {
                        setResultStatus(formatted, true);
                        logWarn(formatted);
                    }
                });
            }
        });
    }

    /**
     * Marks the active dry-run preview as stale so the user can re-preview with one click.
     */
    public void markPreviewStale() {
        if (!legacyFallbackActive) {
            mappingPreviewPanel.markStale();
        }
    }

    /**
     * Executes local template creation asynchronously from the active modeling document with
     * explicit metadata.
     *
     * @param input template creation metadata
     */
    public void triggerCreate(final TemplateMetadataInput input) {
        Objects.requireNonNull(input, "input");
        submitAsyncTask(() -> {
            beginSelfMutation(ModelTemplateLifecycleEvent.Operation.CREATE);
            String createdId = null;
            boolean succeeded = false;
            try {
                final TemplateEntry created = templateServiceResolver
                        .get()
                        .create(new CreateRequest(
                                input.name(), input.author(), input.description(), input.overwrite()));
                createdId = created.id();
                succeeded = true;
                endSelfMutation(ModelTemplateLifecycleEvent.Operation.CREATE, createdId, true);
                dispatchAsyncResult(() -> {
                    clearPendingSelfMutation(ModelTemplateLifecycleEvent.Operation.CREATE, created.id());
                    refreshCatalog(created.id());
                    setResultStatus(MessageFormat.format(text.apply("status.created"), created.name()), false);
                });
            } catch (final RuntimeException ex) {
                endSelfMutation(ModelTemplateLifecycleEvent.Operation.CREATE, createdId, succeeded);
                final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
                dispatchAsyncResult(() -> {
                    setResultStatus(formatted, true);
                    logWarn(formatted);
                });
            }
        });
    }

    /**
     * Initiates an asynchronous user-authorized {@code .cmo3} read and local template import
     * without blocking the EDT.
     *
     * @param input template metadata for the imported template
     */
    public void triggerImport(final TemplateMetadataInput input) {
        Objects.requireNonNull(input, "input");
        final UserFileAccessService userFiles = userFileServiceResolver.get();
        if (userFiles == null || !userFiles.isAvailable()) {
            setResultStatus(text.apply("error.fileServiceUnavailable"), true);
            return;
        }
        setResultStatus(text.apply("status.importSelecting"), false);
        final UserFileRequest fileRequest = new UserFileRequest(
                IMPORT_FILE_REQUEST_ID,
                text.apply("fileChooser.import.title"),
                List.of("cmo3"),
                UserFileMode.READ,
                UserFileLifetime.ONE_OPERATION);
        userFiles.request(fileRequest).whenComplete((requestResult, requestError) -> {
            if (requestError != null) {
                dispatchIfActive(() ->
                        setResultStatus(TemplateWorkbenchErrorFormatter.formatThrowable(requestError, text), true));
                return;
            }
            if (requestResult == null || requestResult.status() == UserFileRequestStatus.CANCELED) {
                dispatchIfActive(() -> setResultStatus(text.apply("status.importCanceled"), false));
                return;
            }
            if (requestResult.status() != UserFileRequestStatus.GRANTED
                    || requestResult.handle().isEmpty()) {
                dispatchIfActive(() -> setResultStatus(
                        TemplateWorkbenchErrorFormatter.formatUserFileError(
                                requestResult.error().orElse(null), text),
                        true));
                return;
            }
            final UserFileHandle handle = requestResult.handle().get();
            userFiles.readBytesBounded(handle, MAX_IMPORT_BYTES).whenComplete((readResult, readError) -> {
                if (readError != null) {
                    dispatchIfActive(() ->
                            setResultStatus(TemplateWorkbenchErrorFormatter.formatThrowable(readError, text), true));
                    return;
                }
                if (readResult == null || readResult.value().isEmpty()) {
                    dispatchIfActive(() -> setResultStatus(
                            TemplateWorkbenchErrorFormatter.formatUserFileError(
                                    readResult == null
                                            ? null
                                            : readResult.error().orElse(null),
                                    text),
                            true));
                    return;
                }
                if (readResult.truncated()) {
                    dispatchIfActive(() -> setResultStatus(text.apply("error.importFileTooLarge"), true));
                    return;
                }
                final byte[] cmo3Bytes = readResult.value().get();
                completeTemplateImport(input, cmo3Bytes);
            });
        });
    }

    /**
     * Deletes the currently selected {@link Scope#LOCAL} template without prompting (used after
     * confirmation or in unit tests).
     *
     * @return {@code true} if the template was deleted
     */
    public boolean triggerDeleteSelected() {
        final Optional<TemplateEntry> selectedOpt = catalogPanel.selectedTemplate();
        if (selectedOpt.isEmpty()) {
            return false;
        }
        final TemplateEntry entry = selectedOpt.get();
        if (entry.scope() != Scope.LOCAL) {
            setResultStatus(text.apply("error.cannotDeleteOfficial"), true);
            return false;
        }
        beginSelfMutation(ModelTemplateLifecycleEvent.Operation.DELETE);
        boolean deleted = false;
        try {
            deleted = templateServiceResolver.get().delete(entry.id());
            endSelfMutation(ModelTemplateLifecycleEvent.Operation.DELETE, entry.id(), deleted);
            dispatchIfActive(() -> clearPendingSelfMutation(ModelTemplateLifecycleEvent.Operation.DELETE, entry.id()));
            refreshCatalog();
            if (deleted) {
                setResultStatus(MessageFormat.format(text.apply("status.deleted"), entry.name()), false);
            } else {
                setResultStatus(MessageFormat.format(text.apply("status.deleteNotFound"), entry.name()), true);
            }
            return deleted;
        } catch (final RuntimeException ex) {
            endSelfMutation(ModelTemplateLifecycleEvent.Operation.DELETE, entry.id(), false);
            final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
            setResultStatus(formatted, true);
            logWarn(formatted);
            return false;
        }
    }

    /**
     * Applies the currently previewed template using the edited ArtMesh mappings and merge options.
     *
     * @return optional apply result when execution succeeded
     */
    public Optional<ApplyResult> triggerApply() {
        final Optional<ArtMeshMappingState> stateOpt = mappingPreviewPanel.mappingState();
        if (stateOpt.isEmpty()) {
            setResultStatus(text.apply("error.noPreviewToApply"), true);
            return Optional.empty();
        }
        final MergeOptionsConfig mergeConfig = mergeStrategyPanel.currentConfig();
        final ApplyRequest request = stateOpt.get()
                .buildApplyRequest(
                        mappingPreviewPanel.isReplaceAutoMappings(),
                        mergeConfig.idMergeMode(),
                        mergeConfig.toMergeOptions());
        try {
            final ApplyResult result = templateServiceResolver.get().apply(request);
            final String summary = MessageFormat.format(
                    text.apply("apply.result.summary"),
                    result.appliedMappings().size(),
                    result.addedDeformerIds().size(),
                    result.addedParameterIds().size(),
                    result.totalDeformerCount(),
                    result.totalParameterCount());
            setResultStatus(summary, false);
            logInfo(summary);
            return Optional.of(result);
        } catch (final RuntimeException ex) {
            final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
            setResultStatus(formatted, true);
            logWarn(formatted);
            return Optional.empty();
        }
    }

    /**
     * Initiates the Cubism 5.0 legacy fallback workflow: requests a user-authorized {@code .cmo3}
     * grant via {@link UserFileAccessService} and executes
     * {@link EditorFileCommand#MODELING_TEMPLATE} via {@link EditorCommandService}.
     */
    public void triggerLegacyFileApply() {
        final UserFileAccessService userFiles = userFileServiceResolver.get();
        if (userFiles == null || !userFiles.isAvailable()) {
            legacyFallbackPanel.setStatus(text.apply("error.fileServiceUnavailable"), true);
            return;
        }
        final EditorCommandService commands = editorCommandServiceResolver.get();
        if (commands == null || !commands.isAvailable()) {
            legacyFallbackPanel.setStatus(text.apply("legacy.error.unavailable"), true);
            return;
        }
        legacyFallbackPanel.setBusy(true);
        legacyFallbackPanel.setStatus(text.apply("legacy.status.selecting"), false);
        final UserFileRequest request = new UserFileRequest(
                LEGACY_FILE_REQUEST_ID,
                text.apply("fileChooser.legacyApply.title"),
                List.of("cmo3"),
                UserFileMode.READ,
                UserFileLifetime.ONE_OPERATION);
        userFiles
                .request(request)
                .whenComplete((requestResult, error) -> dispatchIfActive(() -> {
                    legacyFallbackPanel.setBusy(false);
                    if (error != null) {
                        legacyFallbackPanel.setStatus(
                                TemplateWorkbenchErrorFormatter.formatThrowable(error, text), true);
                        return;
                    }
                    if (requestResult == null || requestResult.status() == UserFileRequestStatus.CANCELED) {
                        legacyFallbackPanel.setStatus(text.apply("legacy.status.canceled"), false);
                        return;
                    }
                    if (requestResult.status() != UserFileRequestStatus.GRANTED
                            || requestResult.handle().isEmpty()) {
                        legacyFallbackPanel.setStatus(
                                TemplateWorkbenchErrorFormatter.formatUserFileError(
                                        requestResult.error().orElse(null), text),
                                true);
                        return;
                    }
                    try {
                        final EditorFileCommandRequest cmdRequest = new EditorFileCommandRequest(
                                EditorFileCommand.MODELING_TEMPLATE,
                                requestResult.handle().get(),
                                EditorOverwritePolicy.REJECT_EXISTING);
                        final EditorCommandResult cmdResult = commands.execute(cmdRequest);
                        final String message =
                                TemplateWorkbenchErrorFormatter.formatLegacyCommandResult(cmdResult, text);
                        legacyFallbackPanel.setStatus(message, !cmdResult.executed());
                    } catch (final RuntimeException ex) {
                        final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
                        legacyFallbackPanel.setStatus(formatted, true);
                        logWarn(formatted);
                    }
                }));
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new BorderLayout());
        root.setBackground(TurboismThemeTokens.surfaceBackground());

        cardContainer.setOpaque(false);
        cardContainer.add(buildFullWorkbenchCard(), CARD_FULL);
        cardContainer.add(legacyFallbackPanel, CARD_LEGACY);

        root.add(cardContainer, BorderLayout.CENTER);
        dialog.setContentPane(root);
    }

    private JPanel buildFullWorkbenchCard() {
        final JPanel fullPanel = new JPanel(new BorderLayout(0, 10));
        fullPanel.setOpaque(false);
        fullPanel.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        final JPanel topToolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        topToolbar.setOpaque(false);
        topToolbar.add(createButton);
        topToolbar.add(importButton);
        topToolbar.add(deleteButton);
        topToolbar.add(refreshCatalogButton);
        fullPanel.add(topToolbar, BorderLayout.NORTH);

        final JPanel rightPane = new JPanel(new BorderLayout(0, 10));
        rightPane.setOpaque(false);
        rightPane.add(mappingPreviewPanel, BorderLayout.CENTER);
        rightPane.add(mergeStrategyPanel, BorderLayout.SOUTH);

        final JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalogPanel, rightPane);
        splitPane.setResizeWeight(0.32);
        splitPane.setDividerLocation(310);
        splitPane.setBorder(null);
        splitPane.setOpaque(false);
        fullPanel.add(splitPane, BorderLayout.CENTER);

        final JPanel bottomBar = new JPanel(new BorderLayout(10, 0));
        bottomBar.setOpaque(false);
        bottomBar.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        resultStatusLabel.setForeground(TurboismThemeTokens.textMuted());
        resultStatusLabel.setText(text.apply("status.ready"));
        bottomBar.add(resultStatusLabel, BorderLayout.CENTER);
        bottomBar.add(applyButton, BorderLayout.EAST);
        fullPanel.add(bottomBar, BorderLayout.SOUTH);

        return fullPanel;
    }

    private void switchToFullWorkbench() {
        legacyFallbackActive = false;
        cardLayout.show(cardContainer, CARD_FULL);
    }

    private void switchToLegacyFallback() {
        legacyFallbackActive = true;
        cardLayout.show(cardContainer, CARD_LEGACY);
    }

    private void onTemplateSelected(final TemplateEntry entry) {
        updateDeleteButtonState(entry);
        if (entry == null) {
            previewGeneration.incrementAndGet();
            mappingPreviewPanel.clearPreview(text.apply("mapping.placeholder.selectTemplate"));
            applyButton.setEnabled(false);
            return;
        }
        refreshPreviewFor(entry);
    }

    private void refreshSelectedPreview() {
        catalogPanel.selectedTemplate().ifPresent(this::refreshPreviewFor);
    }

    private void refreshPreviewFor(final TemplateEntry entry) {
        final long gen = previewGeneration.incrementAndGet();
        applyButton.setEnabled(false);
        submitAsyncTask(() -> {
            if (previewGeneration.get() != gen) {
                return;
            }
            try {
                final ModelTemplateService service = templateServiceResolver.get();
                final TemplatePreview preview = service == null
                        ? ModelTemplateService.unavailable().preview(new PreviewRequest(entry.id(), List.of()))
                        : service.preview(new PreviewRequest(entry.id(), List.of()));
                if (previewGeneration.get() != gen) {
                    return;
                }
                dispatchAsyncResult(() -> {
                    if (previewGeneration.get() != gen) {
                        return;
                    }
                    if (!preview.available()) {
                        mappingPreviewPanel.clearPreview(text.apply("mapping.placeholder.previewUnavailable"));
                        applyButton.setEnabled(false);
                        return;
                    }
                    mappingPreviewPanel.setPreview(preview);
                    applyButton.setEnabled(true);
                });
            } catch (final UnsupportedOperationException ex) {
                if (previewGeneration.get() != gen) {
                    return;
                }
                dispatchAsyncResult(() -> {
                    if (previewGeneration.get() == gen) {
                        switchToLegacyFallback();
                    }
                });
            } catch (final RuntimeException ex) {
                if (previewGeneration.get() != gen) {
                    return;
                }
                final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
                dispatchAsyncResult(() -> {
                    if (previewGeneration.get() == gen) {
                        mappingPreviewPanel.clearPreview(formatted);
                        applyButton.setEnabled(false);
                        setResultStatus(formatted, true);
                        logWarn(formatted);
                    }
                });
            }
        });
    }

    private void updateDeleteButtonState(final TemplateEntry entry) {
        if (entry == null) {
            deleteButton.setEnabled(false);
            deleteButton.setToolTipText(text.apply("toolbar.delete.tooltip.noSelection"));
        } else if (entry.scope() == Scope.OFFICIAL) {
            deleteButton.setEnabled(false);
            deleteButton.setToolTipText(text.apply("toolbar.delete.tooltip.officialReadOnly"));
        } else {
            deleteButton.setEnabled(true);
            deleteButton.setToolTipText(text.apply("toolbar.delete.tooltip.local"));
        }
    }

    private void promptAndCreateTemplate() {
        final Optional<TemplateMetadataInput> inputOpt = TemplateFormDialogs.promptTemplateMetadata(
                dialog, text.apply("dialog.create.title"), text.apply("button.create"), text);
        if (inputOpt.isEmpty()) {
            return;
        }
        TemplateMetadataInput input = inputOpt.get();
        if (!input.overwrite() && localTemplateNameExists(input.name())) {
            if (!TemplateFormDialogs.confirmOverwrite(dialog, input.name(), text)) {
                return;
            }
            input = new TemplateMetadataInput(input.name(), input.author(), input.description(), true);
        }
        triggerCreate(input);
    }

    private void promptAndImportTemplate() {
        final Optional<TemplateMetadataInput> inputOpt = TemplateFormDialogs.promptTemplateMetadata(
                dialog, text.apply("dialog.import.title"), text.apply("button.chooseFile"), text);
        if (inputOpt.isEmpty()) {
            return;
        }
        TemplateMetadataInput input = inputOpt.get();
        if (!input.overwrite() && localTemplateNameExists(input.name())) {
            if (!TemplateFormDialogs.confirmOverwrite(dialog, input.name(), text)) {
                return;
            }
            input = new TemplateMetadataInput(input.name(), input.author(), input.description(), true);
        }
        triggerImport(input);
    }

    private void confirmAndDeleteSelected() {
        final Optional<TemplateEntry> selectedOpt = catalogPanel.selectedTemplate();
        if (selectedOpt.isEmpty() || selectedOpt.get().scope() != Scope.LOCAL) {
            return;
        }
        if (TemplateFormDialogs.confirmDelete(dialog, selectedOpt.get(), text)) {
            triggerDeleteSelected();
        }
    }

    private void completeTemplateImport(final TemplateMetadataInput input, final byte[] cmo3Bytes) {
        submitAsyncTask(() -> {
            beginSelfMutation(ModelTemplateLifecycleEvent.Operation.IMPORT);
            String importedId = null;
            boolean succeeded = false;
            try {
                final TemplateEntry imported = templateServiceResolver
                        .get()
                        .importTemplate(new ImportRequest(
                                input.name(), input.author(), input.description(), cmo3Bytes, null, input.overwrite()));
                importedId = imported.id();
                succeeded = true;
                endSelfMutation(ModelTemplateLifecycleEvent.Operation.IMPORT, importedId, true);
                dispatchAsyncResult(() -> {
                    clearPendingSelfMutation(ModelTemplateLifecycleEvent.Operation.IMPORT, imported.id());
                    refreshCatalog(imported.id());
                    setResultStatus(MessageFormat.format(text.apply("status.imported"), imported.name()), false);
                });
            } catch (final RuntimeException ex) {
                endSelfMutation(ModelTemplateLifecycleEvent.Operation.IMPORT, importedId, succeeded);
                final String formatted = TemplateWorkbenchErrorFormatter.formatThrowable(ex, text);
                dispatchAsyncResult(() -> {
                    setResultStatus(formatted, true);
                    logWarn(formatted);
                });
            }
        });
    }

    private boolean localTemplateNameExists(final String name) {
        return catalogPanel.allEntries().stream()
                .anyMatch(e -> e.scope() == Scope.LOCAL && e.name().equalsIgnoreCase(name));
    }

    private void closeAndCancelWork() {
        if (closed.compareAndSet(false, true)) {
            catalogGeneration.incrementAndGet();
            previewGeneration.incrementAndGet();
            worker.shutdownNow();
            synchronized (mutationLock) {
                inFlightSelfMutations.clear();
                consumedInFlightSelfEvents.clear();
                pendingSelfMutations.clear();
            }
        }
    }

    private boolean isActive() {
        return !closed.get() && generationActive.getAsBoolean() && dialog.isDisplayable();
    }

    private void submitAsyncTask(final Runnable workerTask) {
        if (closed.get() || !generationActive.getAsBoolean() || worker.isShutdown()) {
            return;
        }
        pendingAsyncTasks.incrementAndGet();
        try {
            worker.execute(() -> {
                try {
                    if (closed.get() || !generationActive.getAsBoolean()) {
                        return;
                    }
                    workerTask.run();
                } finally {
                    pendingAsyncTasks.decrementAndGet();
                }
            });
        } catch (final RejectedExecutionException ignored) {
            pendingAsyncTasks.decrementAndGet();
        }
    }

    private void dispatchAsyncResult(final Runnable edtTask) {
        if (closed.get() || !generationActive.getAsBoolean()) {
            return;
        }
        pendingAsyncTasks.incrementAndGet();
        try {
            uiScheduler.runOnUiThread(() -> {
                try {
                    if (isActive()) {
                        edtTask.run();
                    }
                } finally {
                    pendingAsyncTasks.decrementAndGet();
                }
            });
        } catch (final RuntimeException ex) {
            pendingAsyncTasks.decrementAndGet();
            throw ex;
        }
    }

    private void dispatchIfActive(final Runnable task) {
        if (closed.get() || !generationActive.getAsBoolean()) {
            return;
        }
        uiScheduler.runOnUiThread(() -> {
            if (isActive()) {
                task.run();
            }
        });
    }

    private void beginSelfMutation(final ModelTemplateLifecycleEvent.Operation operation) {
        synchronized (mutationLock) {
            inFlightSelfMutations.merge(operation, 1, Integer::sum);
        }
    }

    private void endSelfMutation(
            final ModelTemplateLifecycleEvent.Operation operation, final String templateId, final boolean succeeded) {
        synchronized (mutationLock) {
            final int remaining = Math.max(0, inFlightSelfMutations.getOrDefault(operation, 0) - 1);
            if (remaining == 0) {
                inFlightSelfMutations.remove(operation);
            } else {
                inFlightSelfMutations.put(operation, remaining);
            }
            final int consumed = consumedInFlightSelfEvents.getOrDefault(operation, 0);
            if (consumed > 0) {
                if (consumed == 1) {
                    consumedInFlightSelfEvents.remove(operation);
                } else {
                    consumedInFlightSelfEvents.put(operation, consumed - 1);
                }
            } else if (succeeded && templateId != null && !templateId.isBlank()) {
                pendingSelfMutations.add(new PendingSelfMutation(operation, templateId));
            }
        }
    }

    private boolean consumeSelfMutationEvent(
            final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        synchronized (mutationLock) {
            if (inFlightSelfMutations.getOrDefault(operation, 0) > 0) {
                consumedInFlightSelfEvents.merge(operation, 1, Integer::sum);
                return true;
            }
            if (templateId != null) {
                for (int i = 0; i < pendingSelfMutations.size(); i++) {
                    final PendingSelfMutation pending = pendingSelfMutations.get(i);
                    if (pending.operation() == operation && templateId.equals(pending.templateId())) {
                        pendingSelfMutations.remove(i);
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private void clearPendingSelfMutation(
            final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        if (templateId == null) {
            return;
        }
        synchronized (mutationLock) {
            for (int i = 0; i < pendingSelfMutations.size(); i++) {
                final PendingSelfMutation pending = pendingSelfMutations.get(i);
                if (pending.operation() == operation && templateId.equals(pending.templateId())) {
                    pendingSelfMutations.remove(i);
                    return;
                }
            }
        }
    }

    private record PendingSelfMutation(ModelTemplateLifecycleEvent.Operation operation, String templateId) {}

    private void setResultStatus(final String message, final boolean warning) {
        resultStatusLabel.setText(message == null ? "" : message);
        resultStatusLabel.setForeground(
                warning ? TurboismThemeTokens.warningBanner().foreground() : TurboismThemeTokens.textPrimary());
    }

    private void logInfo(final String message) {
        if (logger != null) {
            logger.info(message);
        }
    }

    private void logWarn(final String message) {
        if (logger != null) {
            logger.warn(message);
        }
    }
}
