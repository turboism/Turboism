package dev.turboism.plugin.canvasbreadcrumbbar.ui;

import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbChain;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNodeKind;
import dev.turboism.plugin.canvasbreadcrumbbar.service.BreadcrumbHierarchyResolver;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Purely event-driven coordinator for the canvas deformer hierarchy breadcrumb bar.
 *
 * <p>No timers or background polling loops are used: refreshes happen exclusively on host startup,
 * {@link SelectionChangedEvent}, {@link ModelObjectLifecycleEvent.After},
 * {@link HistoryLifecycleEvent.After}, and {@link ProjectDocumentLifecycleEvent.After}.</p>
 */
public final class CanvasBreadcrumbBarController implements AutoCloseable {

    /** Contribution identifier registered on the top canvas horizontal strip. */
    public static final String CONTRIBUTION_ID = "canvas-breadcrumb-bar.strip";

    private final PluginContext context;
    private final PluginLogger logger;
    private final UiHostCapabilityService uiHost;
    private final SelectionQueryService selectionQuery;
    private final ModelSelectionService modelSelection;
    private final BreadcrumbHierarchyResolver resolver;
    private final BreadcrumbBarViewBuilder viewBuilder;
    private final DisposableScope scope = new DisposableScope();

    private Registration activeContribution;
    private HorizontalStripView lastPublishedView;
    private boolean lastPublishedVisible;
    private SelectionKey lastPublishedSelectionKey;
    private boolean started;
    private boolean closed;

    /**
     * Creates a new controller bound to {@code context}.
     *
     * @param context plugin runtime context
     */
    public CanvasBreadcrumbBarController(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.uiHost =
                context.services().find(UiHostCapabilityService.class).orElse(UiHostCapabilityService.unavailable());
        this.selectionQuery = context.selectionQuery();
        this.modelSelection =
                context.services().find(ModelSelectionService.class).orElse(ModelSelectionService.unavailable());
        this.resolver = new BreadcrumbHierarchyResolver();
        this.viewBuilder = new BreadcrumbBarViewBuilder(context.localization());
    }

    /**
     * Registers breadcrumb actions, subscribes to lifecycle events, and performs an initial refresh.
     */
    public synchronized void start() {
        if (started || closed) {
            return;
        }
        if (!uiHost.isAvailable()) {
            logger.warn("canvas-breadcrumb-bar: UiHostCapabilityService is unavailable; breadcrumb bar disabled");
            return;
        }
        started = true;

        final PluginLocalization loc = context.localization();
        scope.register(context.actions()
                .register(
                        BreadcrumbBarViewBuilder.ACTION_SELECT,
                        ActionRegistry.Action.internalWidget(
                                BreadcrumbBarViewBuilder.ACTION_SELECT,
                                loc.text("breadcrumb.action.select", "Select Breadcrumb Node"),
                                actionContext -> handleSelectAction(actionContext, false))));
        scope.register(context.actions()
                .register(
                        BreadcrumbBarViewBuilder.ACTION_FOCUS,
                        ActionRegistry.Action.internalWidget(
                                BreadcrumbBarViewBuilder.ACTION_FOCUS,
                                loc.text("breadcrumb.action.focus", "Select and Focus Breadcrumb Node"),
                                actionContext -> handleSelectAction(actionContext, true))));

        scope.register(context.eventBus()
                .subscribe(
                        SelectionChangedEvent.class,
                        EventThreadAffinity.UI,
                        event -> refreshFromSelection(event.currentSelection())));
        scope.register(context.eventBus()
                .subscribe(
                        ModelObjectLifecycleEvent.After.class,
                        EventThreadAffinity.UI,
                        event -> invalidateAndRefreshFromCurrentSelection()));
        scope.register(context.eventBus()
                .subscribe(
                        HistoryLifecycleEvent.After.class,
                        EventThreadAffinity.UI,
                        event -> invalidateAndRefreshFromCurrentSelection()));
        scope.register(context.eventBus()
                .subscribe(
                        ProjectDocumentLifecycleEvent.After.class,
                        EventThreadAffinity.UI,
                        this::onProjectDocumentAfter));
        scope.register(uiHost.onUiHostReady(this::refreshFromCurrentSelection));

        refreshFromCurrentSelection();
    }

    /**
     * Refreshes the breadcrumb strip by querying the current selection snapshot from the host.
     */
    public synchronized void refreshFromCurrentSelection() {
        if (!started || closed) {
            return;
        }
        if (!selectionQuery.isAvailable()) {
            lastPublishedSelectionKey = null;
            publish(BreadcrumbBarViewBuilder.emptyView(), false);
            return;
        }
        try {
            refreshFromSelection(selectionQuery.currentSelection());
        } catch (CubismServiceException | IllegalStateException | UnsupportedOperationException ignored) {
            lastPublishedSelectionKey = null;
            publish(BreadcrumbBarViewBuilder.emptyView(), false);
        }
    }

    /**
     * Refreshes the breadcrumb strip from an already-observed {@link SelectionSummary}.
     *
     * @param selection observed selection summary
     */
    public synchronized void refreshFromSelection(final SelectionSummary selection) {
        if (!started || closed) {
            return;
        }
        if (selection == null) {
            lastPublishedSelectionKey = null;
            publish(BreadcrumbBarViewBuilder.emptyView(), false);
            return;
        }
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            lastPublishedSelectionKey = null;
            publish(BreadcrumbBarViewBuilder.emptyView(), false);
            return;
        }
        final SelectionKey selectionKey = SelectionKey.from(selection);
        if (activeContribution != null
                && resolver.isCachedFor(model)
                && selectionKey.equals(lastPublishedSelectionKey)) {
            return;
        }
        try {
            final Optional<BreadcrumbChain> chain = resolver.resolve(model, selection);
            if (chain.isEmpty()) {
                publish(BreadcrumbBarViewBuilder.emptyView(), false);
                lastPublishedSelectionKey = selectionKey;
                return;
            }
            publish(viewBuilder.build(chain.get()), true);
            lastPublishedSelectionKey = selectionKey;
        } catch (RuntimeException failure) {
            logger.warn("canvas-breadcrumb-bar: failed to resolve deformer hierarchy: " + failure.getMessage());
            lastPublishedSelectionKey = null;
            publish(BreadcrumbBarViewBuilder.emptyView(), false);
        }
    }

    private synchronized void invalidateAndRefreshFromCurrentSelection() {
        invalidateCache();
        refreshFromCurrentSelection();
    }

    private void invalidateCache() {
        resolver.invalidate();
        lastPublishedSelectionKey = null;
    }

    private void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        synchronized (this) {
            invalidateCache();
            if (event.operation() == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
                if (started && !closed) {
                    publish(BreadcrumbBarViewBuilder.emptyView(), false);
                }
                return;
            }
        }
        refreshFromCurrentSelection();
    }

    private void handleSelectAction(final ActionRegistry.ActionContext actionContext, final boolean focusViewport) {
        if (!modelSelection.isAvailable()) {
            return;
        }
        final Optional<UiActionEvent> uiEvent = actionContext.uiEvent();
        if (uiEvent.isEmpty() || !(uiEvent.get().value() instanceof UiActionEvent.SelectionValue selectionValue)) {
            return;
        }
        final Optional<ModelObjectReference> target = BreadcrumbNodeKind.decodeToken(selectionValue.value());
        if (target.isEmpty()) {
            return;
        }
        final ModelSelectionResult result = modelSelection.selectObject(target.get(), focusViewport);
        if (result.status() == ModelSelectionResult.SelectionStatus.SELECTED) {
            refreshFromCurrentSelection();
        }
    }

    private CubismModel activeModelOrNull() {
        final CubismModelAccess modelAccess = context.cubism().model();
        if (modelAccess == null || !modelAccess.isAvailable()) {
            return null;
        }
        try {
            return modelAccess.active();
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private void publish(final HorizontalStripView view, final boolean visible) {
        if (activeContribution != null && visible == lastPublishedVisible && Objects.equals(view, lastPublishedView)) {
            return;
        }
        final HorizontalPanelContribution contribution = new HorizontalPanelContribution(
                CONTRIBUTION_ID, view, HorizontalToolbarContribution.HorizontalSide.TOP, visible);
        final Registration next = uiHost.contributeHorizontalPanel(contribution);
        final Registration previous = activeContribution;
        activeContribution = next;
        lastPublishedView = view;
        lastPublishedVisible = visible;
        if (previous != null) {
            previous.close();
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        started = false;
        invalidateCache();
        final Registration previous = activeContribution;
        activeContribution = null;
        lastPublishedView = null;
        lastPublishedVisible = false;
        if (previous != null) {
            previous.close();
        }
        try {
            scope.close();
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("CanvasBreadcrumbBarController close failed", e);
        }
    }

    private record SelectionKey(
            List<ModelObjectId> selectedModelObjectIds,
            List<DeformerId> selectedDeformerIds,
            List<ArtMeshId> selectedArtMeshIds,
            int extraSelectionCount) {
        private static SelectionKey from(final SelectionSummary selection) {
            return new SelectionKey(
                    selection.selectedModelObjectIds(),
                    selection.selectedDeformerIds(),
                    selection.selectedArtMeshIds(),
                    BreadcrumbHierarchyResolver.computeExtraSelectionCount(selection));
        }
    }
}
