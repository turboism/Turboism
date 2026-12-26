package dev.turboism.plugin.recentprojectboard;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewDeletedEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import java.io.IOException;
import java.io.InputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Renders a recent-project board over the empty Cubism modeling viewport.
 *
 * <p>The plugin contributes a runtime-owned viewport board. The runtime overlays it on the
 * native OpenGL viewport only while no document is open, and hides it as soon as a project is
 * loaded. Each card shows the cached thumbnail from the official recent-preview plugin;
 * double-clicking a card opens the corresponding project through
 * {@link RecentFileService#open(RecentFileId)}. With no recent files, the centered empty
 * state offers links to create a new model or open the native New Animation flow.</p>
 *
 * <p>The plugin depends on {@code dev.turboism.plugin.recent-preview} and subscribes to its
 * public {@code thumbnail.captured} event. The dependency is declared with
 * {@code ordering: after} so the provider is admitted before this plugin imports its event
 * contract; the provider replays a bounded disk-cache snapshot shortly after startup, which
 * arrives after this subscriber is installed.</p>
 */
@SuppressWarnings("deprecation") // Retains legacy ModelFileHooks compatibility until migrated to EventBus
public final class RecentProjectBoardPlugin implements TurboismPlugin, ModelFileHooks {

    static final String PANEL_ID = "recent-project-board.viewport";
    static final String OPEN_ACTION_ID = "recent-project-board.open";
    static final String CREATE_ACTION_ID = "recent-project-board.create";
    static final String CREATE_ANIMATION_ACTION_ID = "recent-project-board.create-animation";
    static final String LAYOUT_ACTION_ID = "recent-project-board.layout";
    static final String DELETE_ACTION_ID = "recent-project-board.delete";
    static final String PIN_ACTION_ID = "recent-project-board.pin";
    static final String SEARCH_ACTION_ID = "recent-project-board.search";
    static final String TYPE_FILTER_ACTION_ID = "recent-project-board.type-filter";
    static final String CLEAR_FILTER_ACTION_ID = "recent-project-board.clear-filter";
    static final String PRUNE_PINS_ACTION_ID = "recent-project-board.prune-pins";
    static final String PANEL_PLACEMENT = "viewport";
    static final int IMAGE_MAX_WIDTH = 220;
    static final int IMAGE_MAX_HEIGHT = 220;
    static final int PANEL_PRIORITY = 20;
    /** Pins the header title block so the header controls keep a stable place beside it. */
    static final int HEADER_TEXT_WIDTH = 360;
    /** Header control cell height; the controls are centered inside it. */
    static final int HEADER_CONTROL_HEIGHT = 34;
    /** Thumbnail column width of one single-row card. */
    static final int ROW_PREVIEW_WIDTH = 96;
    /** Thumbnail height of one single-row card; the card is only slightly taller. */
    static final int ROW_PREVIEW_HEIGHT = 64;
    /** Left inset of a single-row card's name and timestamp, keeping them off the thumbnail. */
    static final int ROW_TEXT_INSET = 16;

    /** Extension identifying Cubism animation project files. */
    private static final String ANIMATION_PROJECT_EXTENSION = ".can3";

    /** Relative icon size inside a grid preview cell so native file icons balance model thumbnails. */
    private static final double ANIMATION_ICON_GRID_RATIO = 0.65d;

    /** Logical native icon size inside a single-row card's thumbnail cell. */
    private static final int ROW_ANIMATION_ICON_SIZE = 48;

    /** Height reserved for the card action row so cards without a delete control stay aligned. */
    private static final int CARD_ACTION_BAR_HEIGHT = 30;

    /** Breathing room above the board title, so the header never touches the overlay edge. */
    private static final int HEADER_TOP_INSET = 10;
    /** Left inset that keeps the header text off the overlay edge. */
    private static final int HEADER_LEFT_INSET = 12;

    /** Bundled Lucide mask used by the per-card delete control. */
    private static final String DELETE_ICON_NAME = "trash-2";

    /** Bundled Lucide mask used by the header layout control. */
    private static final String LAYOUT_ICON_NAME = "layout-grid";

    /** Bundled Lucide mask used by the header New Model control. */
    private static final String CREATE_ICON_NAME = "plus";

    /** Bundled Lucide mask used by the header New Animation control. */
    private static final String CREATE_ANIMATION_ICON_NAME = "clapperboard";

    /** Bundled Lucide mask used by the per-card pin control. */
    private static final String PIN_ICON_NAME = "pin";

    /** Bundled Lucide mask used by the per-card unpin control. */
    private static final String UNPIN_ICON_NAME = "pin-off";

    /** Bundled Lucide mask used by the header clear-filter control. */
    private static final String CLEAR_FILTER_ICON_NAME = "x";

    private static final StoragePath LAYOUT_PATH = new StoragePath(StorageRoot.DATA, "recent-project-board/layout.txt");

    private static final DateTimeFormatter MODIFIED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final Map<String, byte[]> previews = new ConcurrentHashMap<>();
    private final Map<String, byte[]> icons = new ConcurrentHashMap<>();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final AtomicReference<Registration> board = new AtomicReference<>();
    private final AtomicReference<Registration> hostReadyRegistration = new AtomicReference<>();

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization localization;
    private RecentFileService recentFiles;
    private RecentPreviewCacheService previewCache;
    private EditorCommandService editorCommands;
    private UiHostCapabilityService uiHost;
    private UiScheduler uiScheduler;
    private PluginStorage storage = PluginStorage.unavailable();
    private PinnedProjectStore pinnedStore;
    private volatile BoardLayout layout = BoardLayout.SIX;
    private volatile String searchQuery = "";
    private volatile ProjectTypeFilter typeFilter = ProjectTypeFilter.ALL;
    private volatile boolean enabled;

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.localization = context.localization();
        this.recentFiles = context.services().find(RecentFileService.class).orElseGet(RecentFileService::unavailable);
        this.previewCache = context.services()
                .find(RecentPreviewCacheService.class)
                .orElseGet(RecentPreviewCacheService::unavailable);
        this.editorCommands =
                context.services().find(EditorCommandService.class).orElseGet(EditorCommandService::unavailable);
        this.uiHost = context.services().find(UiHostCapabilityService.class).orElse(null);
        this.uiScheduler = context.uiScheduler();
        this.storage = context.storage();
        this.pinnedStore = new PinnedProjectStore(this.storage, this.logger);
        context.disposableScope().register(this::closeBoard);
        loadLayout();
        loadPinnedProjects();
        logger.info("Recent project board initialized");
    }

    @Override
    public void enable() {
        if (enabled) {
            return;
        }
        enabled = true;
        if (uiHost == null || !uiHost.isAvailable()) {
            logger.warn("Recent project board disabled: the UI host service is unavailable");
            return;
        }
        registerAction(
                OPEN_ACTION_ID,
                localization.text("board.open.label", "Open"),
                actionContext -> actionContext.uiEvent().ifPresent(event -> open(event.sourceId())));
        registerAction(
                CREATE_ACTION_ID,
                localization.text("board.create", "Create New Project"),
                ignored -> createNewProject());
        registerAction(
                CREATE_ANIMATION_ACTION_ID,
                localization.text("board.createAnimation", "Create New Animation Project"),
                ignored -> createAnimationProject());
        registerAction(
                LAYOUT_ACTION_ID, localization.text("board.layout.action", "Change layout"), ignored -> cycleLayout());
        registerAction(
                DELETE_ACTION_ID,
                localization.text("board.delete.action", "Delete preview"),
                actionContext -> actionContext.uiEvent().ifPresent(event -> deletePreview(event.sourceId())));
        registerAction(
                PIN_ACTION_ID,
                localization.text("board.pin.action", "Pin project"),
                actionContext -> actionContext.uiEvent().ifPresent(event -> togglePin(event.sourceId())));
        registerAction(
                SEARCH_ACTION_ID,
                localization.text("board.filter.search.label", "Search"),
                actionContext -> actionContext.uiEvent().ifPresent(this::handleSearchEvent));
        registerAction(
                TYPE_FILTER_ACTION_ID,
                localization.text("board.filter.type.label", "Type"),
                actionContext -> actionContext.uiEvent().ifPresent(this::handleTypeFilterEvent));
        registerAction(
                CLEAR_FILTER_ACTION_ID,
                localization.text("board.filter.clear", "Clear Filters"),
                ignored -> clearFilters());
        registerAction(
                PRUNE_PINS_ACTION_ID,
                localization.text("board.pinned.prune", "Clean up unavailable pins"),
                ignored -> pruneMissingPins());
        dispatchRefresh();
        requestCachedPreviews();
        subscribeHostReadiness();
    }

    private void subscribeHostReadiness() {
        final Registration previous = hostReadyRegistration.getAndSet(uiHost.onUiHostReady(() -> {
            if (enabled) {
                dispatchRefresh();
            }
        }));
        if (previous != null) {
            previous.close();
        }
    }

    private void requestCachedPreviews() {
        final RecentPreviewCacheService cache = previewCache;
        if (cache == null || !cache.isAvailable()) {
            return;
        }
        try {
            cache.requestReplay().whenComplete((ignored, failure) -> {
                if (failure != null && enabled) {
                    final PluginLogger currentLogger = logger;
                    if (currentLogger != null) {
                        currentLogger.warn("Recent project board preview replay failed: "
                                + failure.getClass().getSimpleName());
                    }
                }
            });
        } catch (RuntimeException failure) {
            logger.warn("Recent project board preview replay request failed: "
                    + failure.getClass().getSimpleName());
        }
    }

    @Override
    public void disable() {
        enabled = false;
        refreshPending.set(false);
        final Registration readiness = hostReadyRegistration.getAndSet(null);
        if (readiness != null) {
            readiness.close();
        }
        closeBoard();
        previews.clear();
    }

    @Override
    public void shutdown() {
        disable();
        context = null;
        logger = null;
        localization = null;
        recentFiles = null;
        previewCache = null;
        editorCommands = null;
        uiHost = null;
        uiScheduler = null;
    }

    @Override
    public void afterOpenModel(final ProjectFileOperationResult result) {
        dispatchRefresh();
    }

    @Override
    public void afterCreateModel(final ProjectFileOperationResult result) {
        dispatchRefresh();
    }

    @Override
    public void afterCloseModel(final ProjectFileOperationResult result) {
        dispatchRefresh();
    }

    /** Refreshes the board after document-level lifecycle changes, including animation projects. */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (!enabled || !(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        if (after.operation() == ProjectDocumentLifecycleEvent.Operation.OPEN
                || after.operation() == ProjectDocumentLifecycleEvent.Operation.CREATE
                || after.operation() == ProjectDocumentLifecycleEvent.Operation.SAVE
                || after.operation() == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
            dispatchRefresh();
        }
    }

    /** Receives committed thumbnails from the official recent-preview plugin. */
    @SubscribeEvent
    public void onPreview(final RecentPreviewCapturedEvent event) {
        if (!enabled || event == null) {
            return;
        }
        previews.put(event.id().value(), event.image().png());
        dispatchRefresh();
    }

    /**
     * Receives committed deletions from the provider. The provider is authoritative, so the local
     * copy drops even when this board did not request the deletion.
     */
    @SubscribeEvent
    public void onPreviewDeleted(final RecentPreviewDeletedEvent event) {
        if (!enabled || event == null) {
            return;
        }
        previews.remove(event.id().value());
        dispatchRefresh();
    }

    /** One coalesced UI-thread refresh of the board content. */
    void dispatchRefresh() {
        if (!enabled || !refreshPending.compareAndSet(false, true)) {
            return;
        }
        final UiScheduler scheduler = uiScheduler;
        if (scheduler == null) {
            refreshPending.set(false);
            refresh();
            return;
        }
        try {
            scheduler.runOnUiThread(() -> {
                refreshPending.set(false);
                refresh();
            });
        } catch (IllegalStateException fenced) {
            refreshPending.set(false);
            final PluginLogger current = logger;
            if (current != null) {
                current.debug("Recent project board refresh skipped: plugin generation is closed");
            }
        }
    }

    /** Rebuilds and re-contributes the board; must run on the UI thread. */
    void refresh() {
        if (!enabled || uiHost == null || recentFiles == null) {
            return;
        }
        final PanelView content;
        try {
            final List<RecentFileSummary> files = recentFiles.list();
            final Set<String> live = new HashSet<>();
            for (RecentFileSummary file : files) {
                live.add(file.id().value());
            }
            previews.keySet().retainAll(live);
            content = contentFor(files);
        } catch (RuntimeException failure) {
            logger.warn(
                    "Recent project board list failed: " + failure.getClass().getSimpleName());
            replaceContent(PanelView.centered(PanelView.column(
                    PanelView.textCentered(localization.text("board.title", "Recent Files")),
                    PanelView.textCentered(
                            localization.text("board.unavailable", "Recent files are unavailable."), true))));
            return;
        }
        replaceContent(content);
    }

    private void replaceContent(final PanelView content) {
        try {
            final Registration next = uiHost.contributeRecentProjectBoard(new EmbeddedPanelContribution(
                    PANEL_ID,
                    localization.text("board.title", "Recent Files"),
                    PANEL_PLACEMENT,
                    PANEL_PRIORITY,
                    content,
                    false));
            final Registration previous = board.getAndSet(next);
            if (previous != null && previous != next) {
                previous.close();
            }
        } catch (RuntimeException failure) {
            final String reason =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            logger.warn("Recent project board contribution failed: " + reason);
        }
    }

    /** Builds the board content from a recent-file projection. */
    PanelView contentFor(final List<RecentFileSummary> files) {
        final String title = localization.text("board.title", "Recent Files");
        final String subtitle = localization.text("board.subtitle", "Double-click a project to open it");
        if (files == null || files.isEmpty()) {
            final List<PanelView> empty = new ArrayList<>();
            empty.add(PanelView.textCentered(localization.text("board.empty", "No recent projects")));
            if (canCreateNewProject()) {
                empty.add(PanelView.link(
                        CREATE_ACTION_ID, localization.text("board.create", "Create New Project"), CREATE_ACTION_ID));
            }
            if (canCreateAnimationProject()) {
                empty.add(PanelView.link(
                        CREATE_ANIMATION_ACTION_ID,
                        localization.text("board.createAnimation", "Create New Animation Project"),
                        CREATE_ANIMATION_ACTION_ID));
            }
            return PanelView.centered(PanelView.column(empty.toArray(PanelView[]::new)), 420, 220);
        }
        // Partition into pinned and unpinned lists while preserving order and avoiding duplicates.
        final Map<String, RecentFileSummary> byId = new HashMap<>(files.size());
        for (RecentFileSummary file : files) {
            byId.putIfAbsent(file.id().value(), file);
        }
        final List<String> pinnedOrder = pinnedStore != null ? pinnedStore.snapshot() : List.of();
        final Set<String> pinnedAvailableIds = new HashSet<>();
        final List<RecentFileSummary> pinnedFiles = new ArrayList<>();
        for (final String pinnedId : pinnedOrder) {
            final RecentFileSummary pinnedFile = byId.get(pinnedId);
            if (pinnedFile != null && pinnedAvailableIds.add(pinnedId) && matchesFilter(pinnedFile)) {
                pinnedFiles.add(pinnedFile);
            }
        }
        final List<RecentFileSummary> unpinnedFiles = new ArrayList<>();
        for (final RecentFileSummary file : files) {
            if (!pinnedAvailableIds.contains(file.id().value()) && matchesFilter(file)) {
                unpinnedFiles.add(file);
            }
        }
        final int stalePinnedCount = pinnedStore != null ? pinnedStore.missingCount(byId.keySet()) : 0;

        if (pinnedFiles.isEmpty() && unpinnedFiles.isEmpty()) {
            return PanelView.column(header(title, subtitle), emptyFilterContent());
        }

        final PanelView scrollBody;
        if (!pinnedFiles.isEmpty()) {
            final List<PanelView> sections = new ArrayList<>();
            sections.add(sectionHeader(
                    localization.text("board.section.pinned", "Pinned"),
                    stalePinnedCount > 0 ? prunePinsControl(stalePinnedCount) : null));
            sections.add(cardsContainer(pinnedFiles));
            if (!unpinnedFiles.isEmpty()) {
                sections.add(PanelView.separator());
                sections.add(sectionHeader(localization.text("board.section.recent", "Recent Projects"), null));
                sections.add(cardsContainer(unpinnedFiles));
            }
            scrollBody = PanelView.column(sections.toArray(PanelView[]::new));
        } else if (stalePinnedCount > 0) {
            scrollBody = PanelView.column(
                    PanelView.padded(
                            PanelView.spaceBetween(
                                    PanelView.text(
                                            localization.text(
                                                    "board.pinned.unavailableHint",
                                                    "Some pinned projects are not in the current recent list."),
                                            true),
                                    prunePinsControl(stalePinnedCount)),
                            4,
                            HEADER_LEFT_INSET,
                            4,
                            HEADER_LEFT_INSET),
                    cardsContainer(unpinnedFiles));
        } else {
            scrollBody = cardsContainer(unpinnedFiles);
        }
        // The header sits outside the scroll region: inside it, the vertical scrollbar narrowed the
        // viewport and shifted the layout control left whenever the card list overflowed.
        return PanelView.column(header(title, subtitle), PanelView.scroll(scrollBody));
    }

    private PanelView cardsContainer(final List<RecentFileSummary> files) {
        final List<PanelView> cards = new ArrayList<>(files.size());
        for (RecentFileSummary file : files) {
            cards.add(cardFor(file));
        }
        return layout == BoardLayout.ONE
                ? rowList(cards)
                : PanelView.grid(layout.columns(), cards.toArray(PanelView[]::new));
    }

    private PanelView sectionHeader(final String title, final PanelView trailingControl) {
        final PanelView label = PanelView.text(title, true);
        final PanelView row = trailingControl == null ? label : PanelView.spaceBetween(label, trailingControl);
        return PanelView.padded(row, 6, HEADER_LEFT_INSET, 4, HEADER_LEFT_INSET);
    }

    private PanelView prunePinsControl(final int staleCount) {
        final String label =
                localization.text("board.pinned.prune", "Clean up unavailable pins") + " (" + staleCount + ")";
        return PanelView.button(PRUNE_PINS_ACTION_ID, label, PRUNE_PINS_ACTION_ID);
    }

    private PanelView emptyFilterContent() {
        return PanelView.centered(
                PanelView.column(
                        PanelView.textCentered(localization.text("board.filter.empty.title", "No matching projects")),
                        PanelView.textCentered(
                                localization.text(
                                        "board.filter.empty.hint", "Try a different keyword or project type."),
                                true),
                        PanelView.centered(PanelView.button(
                                CLEAR_FILTER_ACTION_ID,
                                localization.text("board.filter.clear", "Clear Filters"),
                                CLEAR_FILTER_ACTION_ID))),
                420,
                220);
    }

    /**
     * One project per row for the single-column layout: the thumbnail stays at its natural size and
     * the card fills the row width, so a screen shows more projects than a grid of tall cards.
     */
    private PanelView rowList(final List<PanelView> rows) {
        final List<PanelView> children = new ArrayList<>();
        for (PanelView row : rows) {
            if (!children.isEmpty()) {
                children.add(PanelView.separator());
            }
            children.add(row);
        }
        return PanelView.column(children.toArray(PanelView[]::new));
    }

    /** Board header: title + create/layout controls above the search and type-filter toolbar. */
    private PanelView header(final String title, final String subtitle) {
        final PanelView titleAndControls = PanelView.spaceBetween(
                PanelView.centered(
                        PanelView.column(PanelView.text(title), PanelView.text(subtitle, true)), HEADER_TEXT_WIDTH, 0),
                PanelView.centered(headerControls(), 0, HEADER_CONTROL_HEIGHT));
        return PanelView.padded(
                PanelView.column(titleAndControls, filterToolbar()),
                HEADER_TOP_INSET,
                HEADER_LEFT_INSET,
                6,
                HEADER_LEFT_INSET);
    }

    private PanelView filterToolbar() {
        final List<PanelView> controls = new ArrayList<>();
        controls.add(PanelView.textInput(
                SEARCH_ACTION_ID,
                localization.text("board.filter.search.label", "Search"),
                searchQuery,
                SEARCH_ACTION_ID));
        controls.add(PanelView.select(
                TYPE_FILTER_ACTION_ID,
                localization.text("board.filter.type.label", "Type"),
                typeFilterOptions(),
                typeFilter.value(),
                TYPE_FILTER_ACTION_ID));
        if (hasActiveFilter()) {
            controls.add(iconControl(
                    CLEAR_FILTER_ICON_NAME,
                    CLEAR_FILTER_ACTION_ID,
                    localization.text("board.filter.clear", "Clear Filters")));
        }
        return PanelView.padded(PanelView.row(controls.toArray(PanelView[]::new)), 6, 0, 0, 0);
    }

    private List<PanelView.Option> typeFilterOptions() {
        return List.of(
                PanelView.option(
                        ProjectTypeFilter.ALL.value(), localization.text("board.filter.type.all", "All Projects")),
                PanelView.option(
                        ProjectTypeFilter.MODEL.value(),
                        localization.text("board.filter.type.model", "Models (.cmo3)")),
                PanelView.option(
                        ProjectTypeFilter.ANIMATION.value(),
                        localization.text("board.filter.type.animation", "Animations (.can3)")));
    }

    private PanelView cardFor(final RecentFileSummary file) {
        return layout == BoardLayout.ONE ? rowCardFor(file) : gridCardFor(file);
    }

    private PanelView gridCardFor(final RecentFileSummary file) {
        final boolean animation = isAnimationProject(file);
        final int imageSize = layout.imageSize();
        final PanelView preview;
        if (animation) {
            final int iconSize = Math.max(1, (int) Math.round(imageSize * ANIMATION_ICON_GRID_RATIO));
            preview = PanelView.centered(
                    PanelView.hostImage(
                            PanelView.HostImageKind.ANIMATION_PROJECT_ICON,
                            thumbnailHoverText(file),
                            localization.text("board.noPreview", "No preview"),
                            iconSize,
                            iconSize),
                    imageSize,
                    imageSize);
        } else {
            final byte[] png = previews.get(file.id().value());
            preview = png == null
                    ? PanelView.centered(
                            PanelView.column(PanelView.textCentered(
                                    localization.text("board.noPreview", "No preview"), true, layout.textScale())),
                            imageSize,
                            imageSize)
                    : PanelView.centered(
                            PanelView.scaledImage(png, thumbnailHoverText(file), imageSize, imageSize),
                            imageSize,
                            imageSize);
        }
        final String modified = file.lastModified().map(MODIFIED_FORMAT::format).orElse("");
        final PanelView pinButton = pinControl(file);
        final PanelView topBar = animation
                ? PanelView.centered(PanelView.spaceBetween(pinButton, PanelView.text("")), 0, CARD_ACTION_BAR_HEIGHT)
                : PanelView.centered(PanelView.spaceBetween(pinButton, deleteControl(file)), 0, CARD_ACTION_BAR_HEIGHT);
        return PanelView.flatCard(
                file.id().value(),
                OPEN_ACTION_ID,
                PanelView.column(
                        topBar,
                        preview,
                        PanelView.textCentered(file.displayName(), false, layout.textScale()),
                        PanelView.textCentered(modified, true, layout.textScale())));
    }

    /**
     * Single-column card: a small thumbnail, a left-aligned name and timestamp centered vertically
     * against it, and the delete control closing the row. The card fills the row width, so one
     * screen shows more projects than a grid of tall cards.
     */
    private PanelView rowCardFor(final RecentFileSummary file) {
        final boolean animation = isAnimationProject(file);
        final PanelView preview;
        if (animation) {
            preview = PanelView.centered(
                    PanelView.hostImage(
                            PanelView.HostImageKind.ANIMATION_PROJECT_ICON,
                            thumbnailHoverText(file),
                            localization.text("board.noPreview", "No preview"),
                            ROW_ANIMATION_ICON_SIZE,
                            ROW_ANIMATION_ICON_SIZE),
                    ROW_PREVIEW_WIDTH,
                    ROW_PREVIEW_HEIGHT);
        } else {
            final byte[] png = previews.get(file.id().value());
            preview = png == null
                    ? PanelView.centered(
                            PanelView.column(PanelView.textCentered(
                                    localization.text("board.noPreview", "No preview"), true, layout.textScale())),
                            ROW_PREVIEW_WIDTH,
                            ROW_PREVIEW_HEIGHT)
                    : PanelView.centered(
                            PanelView.scaledImage(png, thumbnailHoverText(file), ROW_PREVIEW_WIDTH, ROW_PREVIEW_HEIGHT),
                            ROW_PREVIEW_WIDTH,
                            ROW_PREVIEW_HEIGHT);
        }
        final String modified = file.lastModified().map(MODIFIED_FORMAT::format).orElse("");
        // A flat row plus a separator reads as one list; a bordered card plus a separator would
        // draw two competing edges between neighbours.
        final PanelView rowActions =
                animation ? PanelView.row(pinControl(file)) : PanelView.row(pinControl(file), deleteControl(file));
        return PanelView.flatCard(
                file.id().value(),
                OPEN_ACTION_ID,
                PanelView.spaceBetween(
                        PanelView.leftRow(
                                preview,
                                // Natural height keeps the block at its text height, so the row centers
                                // it against the taller thumbnail instead of pinning it to the top.
                                PanelView.padded(
                                        PanelView.column(
                                                PanelView.text(file.displayName(), false, layout.textScale()),
                                                PanelView.text(modified, true, layout.textScale())),
                                        0,
                                        ROW_TEXT_INSET,
                                        0,
                                        0)),
                        rowActions));
    }

    /**
     * Hover text of one thumbnail: the full project path, which tells apart two projects that share
     * a display name.
     *
     * <p>The image node exposes this text as its hover tooltip. A recent entry whose file no longer
     * exists on disk keeps its display name, because the host then reports no path.</p>
     */
    static String thumbnailHoverText(final RecentFileSummary file) {
        return file.path().filter(path -> !path.isBlank()).orElseGet(file::displayName);
    }

    /** Identifies Cubism animation projects ({@code .can3}) by display name or path. */
    static boolean isAnimationProject(final RecentFileSummary file) {
        if (file == null) {
            return false;
        }
        if (file.displayName().toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION)) {
            return true;
        }
        return file.path()
                .map(path -> path.toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION))
                .orElse(false);
    }

    /**
     * Per-card pin/unpin control. The card id is the action source so the handler toggles the
     * matching project's pin state without a separate lookup table.
     */
    private PanelView pinControl(final RecentFileSummary file) {
        final boolean pinned = isPinned(file);
        final String iconName = pinned ? UNPIN_ICON_NAME : PIN_ICON_NAME;
        final byte[] icon = icons.computeIfAbsent(iconName, this::loadIcon);
        final String tooltip = pinned
                ? localization.text("board.unpin.action", "Unpin project")
                : localization.text("board.pin.action", "Pin project");
        return icon.length == 0
                ? PanelView.button(file.id().value(), tooltip, PIN_ACTION_ID)
                : PanelView.iconButton(file.id().value(), icon, tooltip, PIN_ACTION_ID);
    }

    /**
     * Per-card delete control. The card id is the action source, so the handler knows which
     * preview to delete without a separate mapping.
     */
    private PanelView deleteControl(final RecentFileSummary file) {
        final byte[] icon = icons.computeIfAbsent(DELETE_ICON_NAME, this::loadIcon);
        final String tooltip = localization.text("board.delete.action", "Delete preview");
        return icon.length == 0
                ? PanelView.button(file.id().value(), tooltip, DELETE_ACTION_ID)
                : PanelView.iconButton(file.id().value(), icon, tooltip, DELETE_ACTION_ID);
    }

    /** Icon-only layout control; falls back to a text button if the bundled mask is missing. */
    private PanelView layoutControl() {
        final byte[] icon = icons.computeIfAbsent(LAYOUT_ICON_NAME, this::loadIcon);
        final String tooltip = layout.buttonLabel(localization);
        return icon.length == 0
                ? PanelView.button(LAYOUT_ACTION_ID, tooltip, LAYOUT_ACTION_ID)
                : PanelView.iconButton(LAYOUT_ACTION_ID, icon, tooltip, LAYOUT_ACTION_ID);
    }

    /**
     * Header controls: one icon-only button per create action the host currently admits, then the
     * layout control. A control the host cannot dispatch is omitted, so the header never offers an
     * action that would only log a warning.
     */
    private PanelView headerControls() {
        final List<PanelView> controls = new ArrayList<>();
        if (canCreateNewProject()) {
            controls.add(iconControl(
                    CREATE_ICON_NAME, CREATE_ACTION_ID, localization.text("board.create", "Create New Project")));
        }
        if (canCreateAnimationProject()) {
            controls.add(iconControl(
                    CREATE_ANIMATION_ICON_NAME,
                    CREATE_ANIMATION_ACTION_ID,
                    localization.text("board.createAnimation", "Create New Animation Project")));
        }
        controls.add(layoutControl());
        return PanelView.row(controls.toArray(PanelView[]::new));
    }

    /** One icon-only header control; falls back to a text button if the bundled mask is missing. */
    private PanelView iconControl(final String iconName, final String actionId, final String tooltip) {
        final byte[] icon = icons.computeIfAbsent(iconName, this::loadIcon);
        return icon.length == 0
                ? PanelView.button(actionId, tooltip, actionId)
                : PanelView.iconButton(actionId, icon, tooltip, actionId);
    }

    private byte[] loadIcon(final String name) {
        final String path = "/icons/lucide/" + name + ".png";
        try (InputStream stream = RecentProjectBoardPlugin.class.getResourceAsStream(path)) {
            if (stream == null) {
                logger.warn("Recent project board icon is missing: " + path);
                return new byte[0];
            }
            return stream.readAllBytes();
        } catch (IOException failure) {
            logger.warn("Recent project board icon could not be read: " + name);
            return new byte[0];
        }
    }

    /** Board layouts in order of increasing projects per row. */
    enum BoardLayout {
        ONE(1, ROW_PREVIEW_HEIGHT, 1.15f),
        THREE(3, 340, 1.15f),
        SIX(6, 220, 1.0f);

        private static final BoardLayout[] ORDER = values();
        private static final String LAYOUT_LABEL_KEY = "board.layout";
        private static final String DEFAULT_LAYOUT_LABEL = "Layout";
        private static final String PROJECTS_PER_ROW_KEY = "board.layout.projectsPerRow";
        private static final String DEFAULT_PROJECT_PER_ROW = " project per row";
        private static final String DEFAULT_PROJECTS_PER_ROW = " projects per row";
        private static final String LABEL_SEPARATOR = ": ";

        private final int columns;
        private final int imageSize;
        private final float textScale;

        BoardLayout(final int columns, final int imageSize, final float textScale) {
            this.columns = columns;
            this.imageSize = imageSize;
            this.textScale = textScale;
        }

        int columns() {
            return columns;
        }

        int imageSize() {
            return imageSize;
        }

        float textScale() {
            return textScale;
        }

        BoardLayout next() {
            return ORDER[(ordinal() + 1) % ORDER.length];
        }

        String buttonLabel(final PluginLocalization localization) {
            final String label = localization.text(LAYOUT_LABEL_KEY, DEFAULT_LAYOUT_LABEL);
            final String count = localization.isAvailable() && localization.contains(PROJECTS_PER_ROW_KEY)
                    ? localization.format(PROJECTS_PER_ROW_KEY, columns)
                    : columns + (this == ONE ? DEFAULT_PROJECT_PER_ROW : DEFAULT_PROJECTS_PER_ROW);
            return label + LABEL_SEPARATOR + count;
        }

        static BoardLayout parse(final String raw) {
            if (raw == null) return null;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "SIX" -> SIX;
                case "THREE", "FOUR", "TWO" -> THREE;
                case "ONE" -> ONE;
                default -> null;
            };
        }
    }

    /** Loads the persisted layout preference; an unavailable store keeps the default. */
    private void loadLayout() {
        try {
            storage.readUtf8(LAYOUT_PATH, 32)
                    .thenAccept(result -> result.value().ifPresent(value -> {
                        final BoardLayout parsed = BoardLayout.parse(value);
                        if (parsed != null) {
                            layout = parsed;
                            dispatchRefresh();
                        }
                    }));
        } catch (RuntimeException failure) {
            logger.debug("Recent project board layout load skipped: "
                    + failure.getClass().getSimpleName());
        }
    }

    /** Persists the selected layout; a storage failure only loses the preference. */
    private void saveLayout() {
        try {
            storage.writeUtf8Atomic(LAYOUT_PATH, layout.name());
        } catch (RuntimeException failure) {
            logger.debug("Recent project board layout save skipped: "
                    + failure.getClass().getSimpleName());
        }
    }

    /** Cycles to the next layout and re-contributes the board. */
    void cycleLayout() {
        layout = layout.next();
        saveLayout();
        dispatchRefresh();
    }

    /** Project type filter options for the board toolbar. */
    enum ProjectTypeFilter {
        ALL("all"),
        MODEL("model"),
        ANIMATION("animation");

        private final String value;

        ProjectTypeFilter(final String value) {
            this.value = value;
        }

        String value() {
            return value;
        }

        boolean matches(final RecentFileSummary file) {
            return switch (this) {
                case ALL -> true;
                case MODEL -> !isAnimationProject(file);
                case ANIMATION -> isAnimationProject(file);
            };
        }

        static ProjectTypeFilter parse(final String raw) {
            if (raw == null || raw.isBlank()) {
                return ALL;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "model", "cmo3" -> MODEL;
                case "animation", "can3" -> ANIMATION;
                default -> ALL;
            };
        }
    }

    private void loadPinnedProjects() {
        final PinnedProjectStore store = pinnedStore;
        if (store == null) {
            return;
        }
        store.loadAsync().thenAccept(loaded -> {
            if (enabled) {
                dispatchRefresh();
            }
        });
    }

    boolean isPinned(final RecentFileSummary file) {
        return file != null
                && pinnedStore != null
                && pinnedStore.isPinned(file.id().value());
    }

    boolean hasActiveFilter() {
        return !searchQuery.isBlank() || typeFilter != ProjectTypeFilter.ALL;
    }

    boolean matchesFilter(final RecentFileSummary file) {
        if (file == null || !typeFilter.matches(file)) {
            return false;
        }
        final String trimmed = searchQuery.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        final String needle = trimmed.toLowerCase(Locale.ROOT);
        if (file.displayName().toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        return file.path()
                .map(path -> path.toLowerCase(Locale.ROOT).contains(needle))
                .orElse(false);
    }

    void togglePin(final String idValue) {
        if (idValue == null || idValue.isBlank() || pinnedStore == null) {
            return;
        }
        pinnedStore.toggle(idValue);
        dispatchRefresh();
    }

    void setSearchQuery(final String query) {
        final String normalized = query == null ? "" : query;
        if (!normalized.equals(searchQuery)) {
            searchQuery = normalized;
            dispatchRefresh();
        }
    }

    void setTypeFilter(final ProjectTypeFilter filter) {
        final ProjectTypeFilter next = filter == null ? ProjectTypeFilter.ALL : filter;
        if (next != typeFilter) {
            typeFilter = next;
            dispatchRefresh();
        }
    }

    void clearFilters() {
        final boolean changed = !searchQuery.isEmpty() || typeFilter != ProjectTypeFilter.ALL;
        searchQuery = "";
        typeFilter = ProjectTypeFilter.ALL;
        if (changed) {
            dispatchRefresh();
        }
    }

    void pruneMissingPins() {
        if (pinnedStore == null || recentFiles == null) {
            return;
        }
        final Set<String> live = new HashSet<>();
        try {
            for (RecentFileSummary file : recentFiles.list()) {
                live.add(file.id().value());
            }
        } catch (RuntimeException failure) {
            logger.warn(
                    "Recent project board prune skipped: " + failure.getClass().getSimpleName());
            return;
        }
        pinnedStore.pruneMissing(live);
        dispatchRefresh();
    }

    private void handleSearchEvent(final UiActionEvent event) {
        if (event.value() instanceof UiActionEvent.TextValue textValue) {
            setSearchQuery(textValue.value());
        }
    }

    private void handleTypeFilterEvent(final UiActionEvent event) {
        if (event.value() instanceof UiActionEvent.SelectionValue selectionValue) {
            setTypeFilter(ProjectTypeFilter.parse(selectionValue.value()));
        } else if (event.value() instanceof UiActionEvent.TextValue textValue) {
            setTypeFilter(ProjectTypeFilter.parse(textValue.value()));
        }
    }

    /** Test hook: the current search query. */
    String searchQuery() {
        return searchQuery;
    }

    /** Test hook: the current project type filter. */
    ProjectTypeFilter typeFilter() {
        return typeFilter;
    }

    /** Test hook: snapshot of pinned project IDs. */
    List<String> pinnedIds() {
        return pinnedStore != null ? pinnedStore.snapshot() : List.of();
    }

    /** Test hook: the current layout. */
    BoardLayout layout() {
        return layout;
    }

    /** Registers one board action and enrolls it in the plugin's disposable scope. */
    private void registerAction(
            final String actionId, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        try {
            context.disposableScope()
                    .register(context.actions().register(actionId, ActionRegistry.Action.of(actionId, label, handler)));
        } catch (RuntimeException failure) {
            logger.warn("Recent project board action registration failed: "
                    + failure.getClass().getSimpleName());
        }
    }

    /** Whether the host currently admits {@code command} for this plugin. */
    boolean canCreate(final EditorCommand command) {
        final EditorCommandService commands = editorCommands;
        if (commands == null || !commands.isAvailable()) {
            return false;
        }
        try {
            return commands.available().contains(command);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    /** Whether the host currently admits the typed NEW_MODEL command for this plugin. */
    boolean canCreateNewProject() {
        return canCreate(EditorCommand.NEW_MODEL);
    }

    /** Whether the host exposes the native New Animation surface. */
    boolean canCreateAnimationProject() {
        return uiHost != null;
    }

    /** Creates a new model/project through the host's typed NEW_MODEL command. */
    void createNewProject() {
        createProject(EditorCommand.NEW_MODEL);
    }

    /** Opens the host's native New Animation flow. */
    void createAnimationProject() {
        if (!canCreateAnimationProject()) {
            logger.warn("Recent project board cannot create an animation: the UI host is unavailable");
            return;
        }
        try {
            if (!uiHost.createNewAnimationProject()) {
                logger.warn("Recent project board New Animation action was not dispatched");
            }
        } catch (RuntimeException failure) {
            logger.warn("Recent project board New Animation action failed: "
                    + failure.getClass().getSimpleName());
        }
    }

    private void createProject(final EditorCommand command) {
        if (!canCreate(command)) {
            logger.warn("Recent project board cannot create a project: " + command.name() + " is unavailable");
            return;
        }
        try {
            final EditorCommandResult result = editorCommands.execute(command);
            if (!result.executed()) {
                logger.warn("Recent project board " + command.name() + " was not executed: " + result.status());
            }
        } catch (RuntimeException failure) {
            logger.warn("Recent project board " + command.name() + " failed: "
                    + failure.getClass().getSimpleName());
        }
    }

    /** Opens one recent project by its opaque id. */
    void open(final String idValue) {
        if (idValue == null || idValue.isBlank() || recentFiles == null) {
            return;
        }
        try {
            final boolean dispatched = recentFiles.open(new RecentFileId(idValue));
            if (!dispatched) {
                logger.warn("Recent project board could not open the selected recent file");
            }
        } catch (RuntimeException failure) {
            logger.warn(
                    "Recent project board open failed: " + failure.getClass().getSimpleName());
        }
    }

    /**
     * Deletes the cached preview of one card. The provider owns the cache, so this only asks it.
     *
     * <p>The thumbnail drops on the press, before the provider round-trip, so the card answers the
     * click without waiting for the cache write path. The provider stays authoritative: a rejected
     * deletion puts the thumbnail back, because the cached image still exists.</p>
     */
    void deletePreview(final String idValue) {
        if (idValue == null || idValue.isBlank()) {
            return;
        }
        final RecentPreviewCacheService cache = previewCache;
        if (cache == null || !cache.isAvailable()) {
            logger.warn("Recent project board cannot delete a preview: the preview cache is unavailable");
            return;
        }
        final RecentFileId id = new RecentFileId(idValue);
        final byte[] dropped = previews.remove(idValue);
        if (dropped != null) {
            dispatchRefresh();
        }
        try {
            cache.delete(id).whenComplete((removed, failure) -> {
                if (failure != null) {
                    logger.warn("Recent project board preview deletion failed: "
                            + failure.getClass().getSimpleName());
                    restorePreview(idValue, dropped);
                    return;
                }
                if (dropped == null && previews.remove(idValue) != null) {
                    dispatchRefresh();
                }
                if (Boolean.TRUE.equals(removed)) {
                    logger.debug("Recent project board deleted the preview of " + idValue);
                }
            });
        } catch (RuntimeException failure) {
            logger.warn("Recent project board preview deletion failed: "
                    + failure.getClass().getSimpleName());
            restorePreview(idValue, dropped);
        }
    }

    /** Puts back a thumbnail whose provider deletion failed, so the board never hides a cached image. */
    private void restorePreview(final String idValue, final byte[] png) {
        if (png == null) {
            return;
        }
        previews.putIfAbsent(idValue, png);
        dispatchRefresh();
    }

    private void closeBoard() {
        final Registration current = board.getAndSet(null);
        if (current != null) {
            try {
                current.close();
            } catch (RuntimeException failure) {
                final PluginLogger currentLogger = logger;
                if (currentLogger != null) {
                    currentLogger.warn("Recent project board close failed: "
                            + failure.getClass().getSimpleName());
                }
            }
        }
    }

    /** Test hook: whether the board is currently enabled. */
    boolean isEnabled() {
        return enabled;
    }
}
