package dev.turboism.plugin.recentprojectboard;

import dev.turboism.plugin.recentprojectboard.service.PinnedProjectStore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewDeletedEvent;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.test.Stubs;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class RecentProjectBoardPluginTest {

    private static final byte[] ONE_PIXEL_PNG = java.util.Base64.getDecoder()
            .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    @Test
    void enableContributesViewportBoardWithRecentCards() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(file));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final UiHostCapabilityService uiHost = uiHost(contributions);
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost, actions));
        plugin.enable();

        assertEquals(1, contributions.size());
        final EmbeddedPanelContribution contribution = contributions.get(0);
        assertEquals(RecentProjectBoardPlugin.PANEL_ID, contribution.id());
        assertEquals(RecentProjectBoardPlugin.PANEL_PLACEMENT, contribution.placement());
        assertEquals(1, cards(contribution.content()).size());
        assertEquals("one", cards(contribution.content()).get(0).id());
        assertFalse(cards(contribution.content()).get(0).bordered(), "grid cards must not draw borders");
        assertEquals(1, actionsMarkedOpen(actions).size());
    }

    @Test
    void uiEventBoardCallbacksDeclareInternalWidgetScopeWhileGlobalCommandsRemainGlobal() {
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of());
        final UiHostCapabilityService uiHost = uiHost(new CopyOnWriteArrayList<>());
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost, actions));
        plugin.enable();

        final Set<String> expectedInternal = Set.of(
                RecentProjectBoardPlugin.OPEN_ACTION_ID,
                RecentProjectBoardPlugin.DELETE_ACTION_ID,
                RecentProjectBoardPlugin.PIN_ACTION_ID,
                RecentProjectBoardPlugin.SEARCH_ACTION_ID,
                RecentProjectBoardPlugin.TYPE_FILTER_ACTION_ID);
        final Set<String> expectedGlobal = Set.of(
                RecentProjectBoardPlugin.CREATE_ACTION_ID,
                RecentProjectBoardPlugin.CREATE_ANIMATION_ACTION_ID,
                RecentProjectBoardPlugin.LAYOUT_ACTION_ID,
                RecentProjectBoardPlugin.CLEAR_FILTER_ACTION_ID,
                RecentProjectBoardPlugin.PRUNE_PINS_ACTION_ID);

        assertEquals(10, actions.size());
        for (final ActionRegistry.Action action : actions) {
            if (expectedInternal.contains(action.id())) {
                assertEquals(
                        ActionScope.INTERNAL_WIDGET, action.scope(), "Expected INTERNAL_WIDGET for " + action.id());
            } else {
                assertTrue(expectedGlobal.contains(action.id()), "Unexpected action " + action.id());
                assertEquals(ActionScope.GLOBAL_COMMAND, action.scope(), "Expected GLOBAL_COMMAND for " + action.id());
            }
        }
    }

    @Test
    void coldStartHostReadinessCallbackDispatchesBoardRefreshAndUnsubscribesOnDisable() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("cold-1"), "Cold.cmo3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(file));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<Runnable> readyListeners = new CopyOnWriteArrayList<>();
        final AtomicInteger unsubscribed = new AtomicInteger();
        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "contributeRecentProjectBoard" -> {
                        contributions.add((EmbeddedPanelContribution) args[0]);
                        yield (Registration) () -> {};
                    }
                    case "onUiHostReady" -> {
                        final Runnable listener = (Runnable) args[0];
                        readyListeners.add(listener);
                        yield (Registration) () -> {
                            readyListeners.remove(listener);
                            unsubscribed.incrementAndGet();
                        };
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost, new ArrayList<>()));
        plugin.enable();

        assertEquals(1, contributions.size(), "initial enable refresh");
        assertEquals(1, readyListeners.size(), "enable must subscribe to host UI readiness");

        readyListeners.get(0).run();
        assertEquals(2, contributions.size(), "host readiness signal must trigger a board refresh");

        plugin.disable();
        assertEquals(1, unsubscribed.get(), "disable must close the host readiness subscription");
        assertTrue(readyListeners.isEmpty());
    }

    @Test
    void animationProjectCardsRenderNativeHostIconWithoutDeleteControlAndRefreshOnDocumentEvents() {
        final RecentFileSummary model = new RecentFileSummary(new RecentFileId("model-1"), "Hero.cmo3");
        final RecentFileSummary animation = new RecentFileSummary(new RecentFileId("anim-1"), "Intro.can3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(model, animation));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost(contributions), new ArrayList<>()));
        plugin.enable();

        final List<PanelView.Card> rendered =
                cards(contributions.get(contributions.size() - 1).content());
        assertEquals(2, rendered.size());
        assertFalse(rendered.get(0).bordered());
        assertFalse(rendered.get(1).bordered());
        assertTrue(
                containsHostImage(rendered.get(1).content(), PanelView.HostImageKind.ANIMATION_PROJECT_ICON),
                "animation project card must render the native host icon");
        assertFalse(
                containsActionButton(rendered.get(1).content(), RecentProjectBoardPlugin.DELETE_ACTION_ID),
                "animation project card must not show a delete-preview control");

        final EmbeddedPanelContribution before = contributions.get(contributions.size() - 1);
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                Optional.of("Intro.can3"),
                Optional.of(DocumentKind.ANIMATION_SCENE)));
        assertTrue(
                contributions.get(contributions.size() - 1) != before,
                "closing an animation document must refresh the board");
    }

    @Test
    void gridCardPlacesPinControlAdjacentToDeleteControl() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final PanelView.Card card = cards(plugin.contentFor(List.of(file))).get(0);
        final PanelView.Column content = assertInstanceOf(PanelView.Column.class, card.content());
        final PanelView.Centered topBar =
                assertInstanceOf(PanelView.Centered.class, content.children().get(0));
        final PanelView.SpaceBetween bar = assertInstanceOf(PanelView.SpaceBetween.class, topBar.child());
        final PanelView.Row actions = assertInstanceOf(PanelView.Row.class, bar.right());
        assertEquals(2, actions.children().size(), "pin and delete controls must share one action group");
        assertEquals(
                RecentProjectBoardPlugin.PIN_ACTION_ID,
                ((PanelView.IconButton) actions.children().get(0)).actionId());
        assertEquals(
                RecentProjectBoardPlugin.DELETE_ACTION_ID,
                ((PanelView.IconButton) actions.children().get(1)).actionId());
    }

    @Test
    void documentLifecycleAfterEventsRefreshBoardForModelAndAnimationOperations() {
        final RecentFileSummary model = new RecentFileSummary(new RecentFileId("model-1"), "Hero.cmo3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(model));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost(contributions), new ArrayList<>()));
        plugin.enable();

        for (DocumentKind kind : List.of(DocumentKind.MODEL, DocumentKind.ANIMATION_SCENE)) {
            for (ProjectDocumentLifecycleEvent.Operation op : List.of(
                    ProjectDocumentLifecycleEvent.Operation.OPEN,
                    ProjectDocumentLifecycleEvent.Operation.CREATE,
                    ProjectDocumentLifecycleEvent.Operation.SAVE,
                    ProjectDocumentLifecycleEvent.Operation.CLOSE)) {
                final EmbeddedPanelContribution before = contributions.get(contributions.size() - 1);
                plugin.onProjectDocumentLifecycle(
                        new ProjectDocumentLifecycleEvent.After(op, true, Optional.of("doc"), Optional.of(kind)));
                assertTrue(
                        contributions.get(contributions.size() - 1) != before,
                        kind + " " + op + " must refresh the board");
            }
        }

        final EmbeddedPanelContribution beforeIgnored = contributions.get(contributions.size() - 1);
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.Before(
                ProjectDocumentLifecycleEvent.Operation.OPEN, Optional.of("doc"), Optional.of(DocumentKind.MODEL)));
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN,
                false,
                Optional.of("doc"),
                Optional.of(DocumentKind.MODEL)));
        assertTrue(
                contributions.get(contributions.size() - 1) == beforeIgnored,
                "non-After and failed document events must not refresh");
    }

    private static boolean containsHostImage(final PanelView view, final PanelView.HostImageKind kind) {
        if (view instanceof PanelView.HostImage image) {
            return image.kind() == kind;
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(child -> containsHostImage(child, kind));
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(child -> containsHostImage(child, kind));
        }
        if (view instanceof PanelView.Centered centered) {
            return containsHostImage(centered.child(), kind);
        }
        if (view instanceof PanelView.SpaceBetween between) {
            return containsHostImage(between.left(), kind) || containsHostImage(between.right(), kind);
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            return containsHostImage(leftRow.left(), kind) || containsHostImage(leftRow.right(), kind);
        }
        if (view instanceof PanelView.Padded padded) {
            return containsHostImage(padded.child(), kind);
        }
        return false;
    }

    private static boolean containsActionButton(final PanelView view, final String actionId) {
        if (view instanceof PanelView.IconButton button) {
            return actionId.equals(button.actionId());
        }
        if (view instanceof PanelView.Button button) {
            return actionId.equals(button.actionId());
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(child -> containsActionButton(child, actionId));
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(child -> containsActionButton(child, actionId));
        }
        if (view instanceof PanelView.Centered centered) {
            return containsActionButton(centered.child(), actionId);
        }
        if (view instanceof PanelView.SpaceBetween between) {
            return containsActionButton(between.left(), actionId) || containsActionButton(between.right(), actionId);
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            return containsActionButton(leftRow.left(), actionId) || containsActionButton(leftRow.right(), actionId);
        }
        if (view instanceof PanelView.Padded padded) {
            return containsActionButton(padded.child(), actionId);
        }
        if (view instanceof PanelView.Scroll scroll) {
            return containsActionButton(scroll.child(), actionId);
        }
        return false;
    }

    @Test
    void previewEventReplacesTheCardContentWithTheCapturedImage() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(file));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final UiHostCapabilityService uiHost = uiHost(contributions);
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost, new ArrayList<>()));
        plugin.enable();
        plugin.onPreview(new RecentPreviewCapturedEvent(
                file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));

        final PanelView cardContent = cards(
                        contributions.get(contributions.size() - 1).content())
                .get(0)
                .content();
        assertTrue(containsScaledImage(cardContent), "the re-contributed card should carry the captured thumbnail");
        assertTrue(
                hasFixedCenteredPlaceholder(cardContent),
                "card with thumbnail should also use a fixed centered box for alignment");
    }

    @Test
    void enableRequestsPreviewReplaySoExistingCachedThumbnailsAppearImmediately() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(file));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        final RecordingPreviewCache cache =
                new RecordingPreviewCache(() -> plugin.onPreview(new RecentPreviewCapturedEvent(
                        file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG))));

        plugin.init(context(
                recentFiles, uiHost(contributions), new ArrayList<>(), EditorCommandService.unavailable(), cache));
        plugin.enable();

        assertEquals(1, cache.replayRequests.get(), "enable must request existing cached previews from provider");
        final PanelView cardContent = cards(
                        contributions.get(contributions.size() - 1).content())
                .get(0)
                .content();
        assertTrue(
                containsScaledImage(cardContent),
                "the board must render replayed thumbnails even when installed after provider startup");
    }

    @Test
    void openActionDispatchesTheRecentFileId() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(List.of(file));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final UiHostCapabilityService uiHost = uiHost(contributions);
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost, actions));
        plugin.enable();
        final ActionRegistry.Action open = actions.stream()
                .filter(action -> RecentProjectBoardPlugin.OPEN_ACTION_ID.equals(action.id()))
                .findFirst()
                .orElseThrow();
        open.handler().accept(new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(UiActionEvent.text("one", "one"));
            }
        });

        assertEquals(List.of(new RecentFileId("one")), recentFiles.opened);
    }

    @Test
    void emptyRecentListRendersTheEmptyState() {
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final UiHostCapabilityService uiHost = uiHost(contributions);
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(List.of()), uiHost, new ArrayList<>()));
        plugin.enable();

        assertTrue(contributions.size() >= 1);
        assertTrue(cards(contributions.get(0).content()).isEmpty());
    }

    @Test
    void emptyBoardShowsCreateLinkAndExecutesNewModel() {
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final UiHostCapabilityService uiHost = uiHost(contributions);
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecordingCommands commands = new RecordingCommands(Set.of(EditorCommand.NEW_MODEL));
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(List.of()), uiHost, actions, commands));
        plugin.enable();

        final PanelView empty = contributions.get(0).content();
        assertTrue(cards(empty).isEmpty());
        assertTrue(containsLink(empty), "the empty board should offer the create-project link");
        assertTrue(plugin.canCreateNewProject());

        final ActionRegistry.Action create = actions.stream()
                .filter(action -> RecentProjectBoardPlugin.CREATE_ACTION_ID.equals(action.id()))
                .findFirst()
                .orElseThrow();
        create.handler().accept(new ActionRegistry.ActionContext() {});

        assertEquals(List.of(EditorCommand.NEW_MODEL), commands.executed);
    }

    @Test
    void emptyBoardShowsAnimationLinkAndExecutesNewAnimation() {
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final AtomicInteger animationCalls = new AtomicInteger();
        final UiHostCapabilityService uiHost = uiHost(contributions, animationCalls);
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(List.of()),
                uiHost,
                actions,
                new RecordingCommands(Set.of(EditorCommand.NEW_MODEL))));
        plugin.enable();

        assertTrue(plugin.canCreateAnimationProject());
        assertTrue(containsLink(contributions.get(0).content()));

        final ActionRegistry.Action createAnimation = actions.stream()
                .filter(action -> RecentProjectBoardPlugin.CREATE_ANIMATION_ACTION_ID.equals(action.id()))
                .findFirst()
                .orElseThrow();
        createAnimation.handler().accept(new ActionRegistry.ActionContext() {});

        assertEquals(1, animationCalls.get());
    }

    /** The header carries one create control per action the host admits, left of the layout control. */
    @Test
    void headerOffersCreateControlsLeftOfTheLayoutControl() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(List.of(file)),
                uiHost(contributions),
                actions,
                new RecordingCommands(Set.of(EditorCommand.NEW_MODEL))));
        plugin.enable();

        final List<PanelView.IconButton> controls =
                headerIconButtons(contributions.get(0).content());
        assertEquals(
                List.of(
                        RecentProjectBoardPlugin.CREATE_ACTION_ID,
                        RecentProjectBoardPlugin.CREATE_ANIMATION_ACTION_ID,
                        RecentProjectBoardPlugin.LAYOUT_ACTION_ID),
                controls.stream().map(PanelView.IconButton::actionId).toList(),
                "the create controls sit left of the layout control");
        assertEquals(
                RecentProjectBoardPlugin.CREATE_ACTION_ID,
                controls.get(0).id(),
                "the New Model control keeps the create action id as its source");
        assertEquals(
                RecentProjectBoardPlugin.CREATE_ANIMATION_ACTION_ID,
                controls.get(1).id());
    }

    /** A create action the host cannot dispatch is not offered at all. */
    @Test
    void headerOmitsACreateControlTheHostCannotDispatch() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(List.of(file)),
                uiHost(contributions),
                new ArrayList<>(),
                new RecordingCommands(Set.of())));
        plugin.enable();

        final List<PanelView.IconButton> controls =
                headerIconButtons(contributions.get(0).content());
        assertEquals(
                List.of(RecentProjectBoardPlugin.CREATE_ANIMATION_ACTION_ID, RecentProjectBoardPlugin.LAYOUT_ACTION_ID),
                controls.stream().map(PanelView.IconButton::actionId).toList());
    }

    @Test
    void searchAndTypeFiltersShareTheTopHeaderRowWithTheRightmostControls() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final PanelView.Row controls = headerControlRow(plugin.contentFor(List.of(file)));
        final List<PanelView> children = controls.children();
        assertTrue(
                children.stream()
                        .map(child -> child instanceof PanelView.Centered centered ? centered.child() : child)
                        .anyMatch(child -> child instanceof PanelView.SearchInput input
                                && RecentProjectBoardPlugin.SEARCH_ACTION_ID.equals(input.actionId())),
                "search field must share the header control row");
        assertTrue(
                children.stream()
                        .map(child -> child instanceof PanelView.Centered centered ? centered.child() : child)
                        .anyMatch(child -> child instanceof PanelView.Select select
                                && RecentProjectBoardPlugin.TYPE_FILTER_ACTION_ID.equals(select.actionId())),
                "type filter must share the header control row");
        assertFalse(
                children.stream()
                        .anyMatch(child -> child instanceof PanelView.IconButton button
                                && RecentProjectBoardPlugin.CLEAR_FILTER_ACTION_ID.equals(button.actionId())),
                "clear button belongs inside the search input, not as a separate header icon");
        assertTrue(
                children.stream()
                        .anyMatch(child -> child instanceof PanelView.IconButton button
                                && RecentProjectBoardPlugin.LAYOUT_ACTION_ID.equals(button.actionId())),
                "layout control must share the header control row");
    }

    @Test
    void searchFilterMatchesFullPathAcrossPathSeparators() {
        final RecentFileSummary file = new RecentFileSummary(
                new RecentFileId("win"),
                "Hero.cmo3",
                Optional.empty(),
                Optional.of("C:\\Projects\\Characters\\Hero.cmo3"));
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        plugin.setSearchQuery("projects/characters");
        assertTrue(plugin.matchesFilter(file));
        plugin.setSearchQuery("Projects\\Characters");
        assertTrue(plugin.matchesFilter(file));
        plugin.setSearchQuery("other/folder");
        assertFalse(plugin.matchesFilter(file));
    }

    @Test
    void cardWithoutPreviewCentersThePlaceholderAndMetadata() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final PanelView content = plugin.contentFor(List.of(file));
        final PanelView cardContent = cards(content).get(0).content();
        assertTrue(hasFixedCenteredPlaceholder(cardContent), "missing preview should use a fixed centered box");
        assertTrue(hasCenteredText(cardContent, "One.cmo3"), "the card name should be centered");
    }

    @Test
    void layoutActionCyclesThroughOneThreeAndSixProjectsPerRow() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final UiHostCapabilityService uiHost = uiHost(contributions);
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(List.of(file)), uiHost, actions));
        plugin.enable();

        assertEquals(RecentProjectBoardPlugin.BoardLayout.SIX, plugin.layout());
        assertEquals(6, gridColumns(contributions.get(0).content()));
        assertEquals(
                "Layout: 6 projects per row", layoutTooltip(contributions.get(0).content()));

        final ActionRegistry.Action layout = actions.stream()
                .filter(action -> RecentProjectBoardPlugin.LAYOUT_ACTION_ID.equals(action.id()))
                .findFirst()
                .orElseThrow();
        layout.handler().accept(new ActionRegistry.ActionContext() {});

        assertEquals(RecentProjectBoardPlugin.BoardLayout.ONE, plugin.layout());
        final PanelView single = contributions.get(contributions.size() - 1).content();
        assertEquals(0, gridColumns(single), "the single-column layout is a row list, not a grid");
        final List<PanelView.Card> rows = cards(single);
        assertEquals(1, rows.size());
        // Flat rows plus separators read as one list; a bordered card would draw a second edge.
        assertFalse(rows.get(0).bordered());
        // The row is a thumbnail-plus-text block with the pin and delete controls closing it on the right.
        final PanelView.SpaceBetween row =
                assertInstanceOf(PanelView.SpaceBetween.class, rows.get(0).content());
        final PanelView.LeftRow block = assertInstanceOf(PanelView.LeftRow.class, row.left());
        assertInstanceOf(PanelView.Centered.class, block.left());
        final PanelView.Row rowActions = assertInstanceOf(PanelView.Row.class, row.right());
        assertEquals(
                List.of(RecentProjectBoardPlugin.PIN_ACTION_ID, RecentProjectBoardPlugin.DELETE_ACTION_ID),
                rowActions.children().stream()
                        .map(child -> assertInstanceOf(PanelView.IconButton.class, child)
                                .actionId())
                        .toList());
        assertEquals(1.15f, textWithValue(single, "One.cmo3").fontScale(), 0.001f);
        assertEquals("Layout: 1 project per row", layoutTooltip(single));

        layout.handler().accept(new ActionRegistry.ActionContext() {});
        assertEquals(RecentProjectBoardPlugin.BoardLayout.THREE, plugin.layout());
        final PanelView three = contributions.get(contributions.size() - 1).content();
        assertEquals(3, gridColumns(three));
        assertEquals(1.15f, textWithValue(three, "One.cmo3").fontScale(), 0.001f);
        assertEquals("Layout: 3 projects per row", layoutTooltip(three));

        layout.handler().accept(new ActionRegistry.ActionContext() {});
        assertEquals(RecentProjectBoardPlugin.BoardLayout.SIX, plugin.layout());
        assertEquals(6, gridColumns(contributions.get(contributions.size() - 1).content()));
    }

    /** The grid layouts center the name and timestamp under the preview. */
    @Test
    void gridLayoutsCenterTheNameAndTimestamp() {
        final RecentFileSummary file = new RecentFileSummary(
                new RecentFileId("one"),
                "One.cmo3",
                java.util.Optional.of(java.time.Instant.EPOCH),
                java.util.Optional.empty());
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final String modified = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.EPOCH);

        for (int step = 0; step < 2; step++) {
            final PanelView content = plugin.contentFor(List.of(file));
            assertTrue(hasCenteredText(content, "One.cmo3"), "the name should be centered in " + plugin.layout());
            assertTrue(hasCenteredText(content, modified), "the timestamp should be centered in " + plugin.layout());
            plugin.cycleLayout();
            plugin.cycleLayout();
        }
    }

    /** The single-row layout left-aligns the name and timestamp beside the thumbnail. */
    @Test
    void singleRowLayoutLeftAlignsTheNameAndTimestamp() {
        final RecentFileSummary file = new RecentFileSummary(
                new RecentFileId("one"),
                "One.cmo3",
                java.util.Optional.of(java.time.Instant.EPOCH),
                java.util.Optional.empty());
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        plugin.cycleLayout();
        assertEquals(RecentProjectBoardPlugin.BoardLayout.ONE, plugin.layout());

        final PanelView content = plugin.contentFor(List.of(file));
        assertFalse(hasCenteredText(content, "One.cmo3"), "the row name should not be centered");
        assertEquals("One.cmo3", textWithValue(content, "One.cmo3").value());
    }

    @Test
    void boardLayoutCyclesAndParsesPersistedValues() {
        assertEquals(RecentProjectBoardPlugin.BoardLayout.THREE, RecentProjectBoardPlugin.BoardLayout.ONE.next());
        assertEquals(RecentProjectBoardPlugin.BoardLayout.SIX, RecentProjectBoardPlugin.BoardLayout.THREE.next());
        assertEquals(RecentProjectBoardPlugin.BoardLayout.ONE, RecentProjectBoardPlugin.BoardLayout.SIX.next());
        assertEquals(RecentProjectBoardPlugin.BoardLayout.THREE, RecentProjectBoardPlugin.BoardLayout.parse("three"));
        assertEquals(RecentProjectBoardPlugin.BoardLayout.ONE, RecentProjectBoardPlugin.BoardLayout.parse(" ONE "));
        assertEquals(RecentProjectBoardPlugin.BoardLayout.THREE, RecentProjectBoardPlugin.BoardLayout.parse("four"));
        assertEquals(RecentProjectBoardPlugin.BoardLayout.THREE, RecentProjectBoardPlugin.BoardLayout.parse("two"));
        assertNull(RecentProjectBoardPlugin.BoardLayout.parse("nope"));
    }

    @Test
    void deleteActionAsksTheProviderToRemoveTheCardPreview() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecordingPreviewCache cache = new RecordingPreviewCache();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(List.of(file)),
                uiHost(contributions),
                actions,
                EditorCommandService.unavailable(),
                cache));
        plugin.enable();
        plugin.onPreview(new RecentPreviewCapturedEvent(
                file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));

        pressDelete(actions, "one");

        assertEquals(List.of(new RecentFileId("one")), cache.deleted);
        final PanelView content = contributions.get(contributions.size() - 1).content();
        assertFalse(
                containsScaledImage(cards(content).get(0).content()),
                "completed deletion must drop the card thumbnail immediately");
    }

    /**
     * The trash button is a direct-manipulation control: the card must drop its thumbnail on the
     * press, not after the provider has finished its cache write path.
     */
    @Test
    void deleteClearsTheCardThumbnailWhileTheProviderDeletionIsStillPending() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final CompletableFuture<Boolean> providerOutcome = new CompletableFuture<>();
        final RecordingPreviewCache cache = new RecordingPreviewCache();
        cache.deleteOutcome = providerOutcome;
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(List.of(file)),
                uiHost(contributions),
                actions,
                EditorCommandService.unavailable(),
                cache));
        plugin.enable();
        plugin.onPreview(new RecentPreviewCapturedEvent(
                file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));

        pressDelete(actions, "one");

        assertFalse(
                containsScaledImage(
                        cards(contributions.get(contributions.size() - 1).content())
                                .get(0)
                                .content()),
                "the thumbnail must clear before the provider reports its outcome");
        providerOutcome.complete(true);
    }

    /** A rejected provider deletion leaves the cached image in place, so the card shows it again. */
    @Test
    void failedProviderDeletionRestoresTheCardThumbnail() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final CompletableFuture<Boolean> providerOutcome = new CompletableFuture<>();
        final RecordingPreviewCache cache = new RecordingPreviewCache();
        cache.deleteOutcome = providerOutcome;
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(List.of(file)),
                uiHost(contributions),
                actions,
                EditorCommandService.unavailable(),
                cache));
        plugin.enable();
        plugin.onPreview(new RecentPreviewCapturedEvent(
                file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));

        pressDelete(actions, "one");
        providerOutcome.completeExceptionally(new IllegalStateException("cache storage is read-only"));

        assertTrue(
                containsScaledImage(
                        cards(contributions.get(contributions.size() - 1).content())
                                .get(0)
                                .content()),
                "a failed deletion must not hide a thumbnail that still exists");
    }

    /** Presses one card's trash control exactly as the host action router does. */
    private static void pressDelete(final List<ActionRegistry.Action> actions, final String cardId) {
        final ActionRegistry.Action delete = actions.stream()
                .filter(action -> RecentProjectBoardPlugin.DELETE_ACTION_ID.equals(action.id()))
                .findFirst()
                .orElseThrow();
        delete.handler().accept(new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(UiActionEvent.text(cardId, cardId));
            }
        });
    }

    @Test
    void deletingAPreviewKeepsTheCardInPlaceWithNoPreviewPlaceholderWithoutRemovingRecord() {
        final List<RecentFileSummary> nineFiles = new ArrayList<>();
        for (int index = 1; index <= 9; index++) {
            nineFiles.add(new RecentFileSummary(new RecentFileId("id-" + index), "Model" + index + ".cmo3"));
        }
        final RecordingRecentFiles recentFiles = new RecordingRecentFiles(nineFiles);
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecordingPreviewCache cache = new RecordingPreviewCache();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost(contributions), actions, EditorCommandService.unavailable(), cache));
        plugin.enable();
        for (RecentFileSummary file : nineFiles) {
            plugin.onPreview(new RecentPreviewCapturedEvent(
                    file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));
        }

        final ActionRegistry.Action delete = actions.stream()
                .filter(action -> RecentProjectBoardPlugin.DELETE_ACTION_ID.equals(action.id()))
                .findFirst()
                .orElseThrow();
        delete.handler().accept(new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(UiActionEvent.text("id-1", "id-1"));
            }
        });

        assertEquals(9, recentFiles.list().size(), "recent-file records must remain untouched");
        final List<PanelView.Card> refreshed =
                cards(contributions.get(contributions.size() - 1).content());
        assertEquals(9, refreshed.size(), "every recent record keeps its card");
        assertEquals("id-1", refreshed.get(0).id(), "the card must stay in place rather than disappearing or moving");
        assertFalse(
                containsScaledImage(refreshed.get(0).content()),
                "the deleted card must switch to the default no-preview placeholder");
        assertTrue(hasFixedCenteredPlaceholder(refreshed.get(0).content()));
        assertTrue(containsScaledImage(refreshed.get(1).content()), "other cards keep their thumbnails");
    }

    @Test
    void providerDeletionDropsTheLocalThumbnail() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(List.of(file)), uiHost(contributions), new ArrayList<>()));
        plugin.enable();
        plugin.onPreview(new RecentPreviewCapturedEvent(
                file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));
        plugin.onPreviewDeleted(new RecentPreviewDeletedEvent(file.id()));

        final PanelView content = contributions.get(contributions.size() - 1).content();
        assertFalse(containsScaledImage(content), "the deleted thumbnail must not stay on the card");
    }

    @Test
    void everyCardCarriesItsOwnDeleteControl() {
        final RecentFileSummary one = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecentFileSummary two = new RecentFileSummary(new RecentFileId("two"), "Two.cmo3");
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(one, two)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final PanelView content = plugin.contentFor(List.of(one, two));
        final List<PanelView.Card> cards = cards(content);
        assertEquals(2, cards.size());
        assertEquals("one", deleteIconId(cards.get(0).content()));
        assertEquals("two", deleteIconId(cards.get(1).content()));
    }

    /** Two projects can share a display name, so the board keeps one card per Recent Files entry. */
    @Test
    void repeatedDisplayNamesKeepOneCardPerRecentEntryInRecentFilesOrder() {
        final RecentFileSummary first = new RecentFileSummary(
                new RecentFileId("first"), "Same.cmo3", Optional.empty(), Optional.of("D:/projects/a/Same.cmo3"));
        final RecentFileSummary second = new RecentFileSummary(
                new RecentFileId("second"), "Same.cmo3", Optional.empty(), Optional.of("D:/projects/b/Same.cmo3"));
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(first, second)),
                uiHost(new CopyOnWriteArrayList<>()),
                new ArrayList<>()));

        final List<PanelView.Card> cards = cards(plugin.contentFor(List.of(first, second)));

        assertEquals(
                List.of("first", "second"),
                cards.stream().map(PanelView.Card::id).toList(),
                "the board must not collapse entries that share a display name");
    }

    /**
     * The native menu keeps more entries than one screen shows, so a fixed card limit hid projects
     * that the Recent Files list still offered. The board renders every entry and scrolls instead.
     */
    @Test
    void rendersEveryRecentEntryWithoutTruncatingTheCardList() {
        final List<RecentFileSummary> files = new ArrayList<>();
        for (int index = 1; index <= 14; index++) {
            files.add(new RecentFileSummary(new RecentFileId("id-" + index), "Model" + index + ".cmo3"));
        }
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(new RecordingRecentFiles(files), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final List<PanelView.Card> cards = cards(plugin.contentFor(files));

        assertEquals(
                files.stream().map(file -> file.id().value()).toList(),
                cards.stream().map(PanelView.Card::id).toList(),
                "the board must keep the native Recent Files order without a card limit");
    }

    /** The thumbnail hovers as the full project path, which separates same-named projects. */
    @Test
    void thumbnailHoverTextIsTheFullProjectPath() {
        final RecentFileSummary file = new RecentFileSummary(
                new RecentFileId("one"), "One.cmo3", Optional.empty(), Optional.of("D:/projects/One.cmo3"));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(List.of(file)), uiHost(contributions), new ArrayList<>()));
        plugin.enable();
        plugin.onPreview(new RecentPreviewCapturedEvent(
                file.id(), file.displayName(), new ScreenshotImage(1, 1, ONE_PIXEL_PNG)));

        final PanelView content = contributions.get(contributions.size() - 1).content();
        assertEquals(
                "D:/projects/One.cmo3",
                scaledImageAltText(cards(content).get(0).content()),
                "the captured thumbnail must hover as the full project path");
        assertEquals(
                "One.cmo3",
                RecentProjectBoardPlugin.thumbnailHoverText(new RecentFileSummary(file.id(), "One.cmo3")),
                "an entry whose file is gone keeps its display name");
    }

    @Test
    void headerSitsOutsideTheScrollRegionSoTheLayoutControlCannotShift() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();
        plugin.init(context(
                new RecordingRecentFiles(List.of(file)), uiHost(new CopyOnWriteArrayList<>()), new ArrayList<>()));

        final PanelView content = plugin.contentFor(List.of(file));
        assertInstanceOf(PanelView.Column.class, content, "the board root is a plain column, not a scroll view");
        final PanelView.Column column = (PanelView.Column) content;
        assertInstanceOf(PanelView.Padded.class, column.children().get(0), "the header comes first");
        assertInstanceOf(PanelView.Scroll.class, column.children().get(1), "only the cards scroll");
    }

    @Test
    void pinningMovesCardsToPinnedSectionWithoutDuplicatesAndPersistsAcrossRestart() {
        final RecentFileSummary model = new RecentFileSummary(
                new RecentFileId("model-1"), "Hero.cmo3", Optional.empty(), Optional.of("D:/projects/chars/Hero.cmo3"));
        final RecentFileSummary anim = new RecentFileSummary(
                new RecentFileId("anim-1"),
                "Intro.can3",
                Optional.empty(),
                Optional.of("D:/projects/scenes/Intro.can3"));
        final RecentFileSummary extra = new RecentFileSummary(
                new RecentFileId("model-2"), "Draft.cmo3", Optional.empty(), Optional.of("D:/projects/tmp/Draft.cmo3"));
        final List<RecentFileSummary> files = List.of(model, anim, extra);
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(
                new RecordingRecentFiles(files),
                uiHost(contributions),
                actions,
                EditorCommandService.unavailable(),
                RecentPreviewCacheService.unavailable(),
                storage));
        plugin.enable();

        invokeAction(actions, RecentProjectBoardPlugin.PIN_ACTION_ID, UiActionEvent.text("anim-1", "anim-1"));

        final PanelView afterPin = contributions.get(contributions.size() - 1).content();
        assertTrue(textWithValue(afterPin, "Pinned") != null, "pinned section header must appear");
        assertTrue(textWithValue(afterPin, "Recent Projects") != null, "recent section header must appear");
        assertEquals(
                List.of("anim-1", "model-1", "model-2"),
                cards(afterPin).stream().map(PanelView.Card::id).toList(),
                "pinned card must move to top without duplicating in Recent Projects");

        // Re-initialize a fresh plugin instance against the same storage to verify persistence.
        final List<EmbeddedPanelContribution> restartedContributions = new CopyOnWriteArrayList<>();
        final RecentProjectBoardPlugin restarted = new RecentProjectBoardPlugin();
        restarted.init(context(
                new RecordingRecentFiles(files),
                uiHost(restartedContributions),
                new ArrayList<>(),
                EditorCommandService.unavailable(),
                RecentPreviewCacheService.unavailable(),
                storage));
        restarted.enable();

        final PanelView afterRestart =
                restartedContributions.get(restartedContributions.size() - 1).content();
        assertEquals(
                List.of("anim-1", "model-1", "model-2"),
                cards(afterRestart).stream().map(PanelView.Card::id).toList(),
                "persisted pin order must survive restart");

        // Unpinning returns the card to the regular recent list in host order.
        invokeAction(actions, RecentProjectBoardPlugin.PIN_ACTION_ID, UiActionEvent.text("anim-1", "anim-1"));
        final PanelView afterUnpin = contributions.get(contributions.size() - 1).content();
        assertNull(textWithValue(afterUnpin, "Pinned"));
        assertEquals(
                List.of("model-1", "anim-1", "model-2"),
                cards(afterUnpin).stream().map(PanelView.Card::id).toList());
    }

    @Test
    void searchAndTypeFiltersUpdateImmediatelyAndEmptyFilterOffersClearButton() {
        final RecentFileSummary hero = new RecentFileSummary(
                new RecentFileId("m1"), "Hero.cmo3", Optional.empty(), Optional.of("D:/art/characters/Hero.cmo3"));
        final RecentFileSummary villain = new RecentFileSummary(
                new RecentFileId("m2"), "Villain.cmo3", Optional.empty(), Optional.of("D:/art/boss/Villain.cmo3"));
        final RecentFileSummary intro = new RecentFileSummary(
                new RecentFileId("a1"), "Intro.can3", Optional.empty(), Optional.of("D:/art/characters/Intro.can3"));
        final List<RecentFileSummary> files = List.of(hero, villain, intro);
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(files), uiHost(contributions), actions));
        plugin.enable();

        // Filter by path fragment (case-insensitive)
        invokeAction(
                actions,
                RecentProjectBoardPlugin.SEARCH_ACTION_ID,
                UiActionEvent.text(RecentProjectBoardPlugin.SEARCH_ACTION_ID, "CHARACTERS"));
        assertEquals(
                List.of("m1", "a1"),
                cards(contributions.get(contributions.size() - 1).content()).stream()
                        .map(PanelView.Card::id)
                        .toList());

        // Narrow further by animation type (.can3)
        invokeAction(
                actions,
                RecentProjectBoardPlugin.TYPE_FILTER_ACTION_ID,
                UiActionEvent.selection(RecentProjectBoardPlugin.TYPE_FILTER_ACTION_ID, "animation"));
        assertEquals(
                List.of("a1"),
                cards(contributions.get(contributions.size() - 1).content()).stream()
                        .map(PanelView.Card::id)
                        .toList());

        // Narrow by model type (.cmo3)
        invokeAction(
                actions,
                RecentProjectBoardPlugin.TYPE_FILTER_ACTION_ID,
                UiActionEvent.selection(RecentProjectBoardPlugin.TYPE_FILTER_ACTION_ID, "model"));
        assertEquals(
                List.of("m1"),
                cards(contributions.get(contributions.size() - 1).content()).stream()
                        .map(PanelView.Card::id)
                        .toList());

        // Unmatched query renders dedicated empty-filter state (not "No recent projects")
        invokeAction(
                actions,
                RecentProjectBoardPlugin.SEARCH_ACTION_ID,
                UiActionEvent.text(RecentProjectBoardPlugin.SEARCH_ACTION_ID, "nonexistent-xyz"));
        final PanelView emptyFilter =
                contributions.get(contributions.size() - 1).content();
        assertTrue(cards(emptyFilter).isEmpty());
        assertTrue(textWithValue(emptyFilter, "No matching projects") != null);
        assertNull(textWithValue(emptyFilter, "No recent projects"));
        assertTrue(containsActionButton(emptyFilter, RecentProjectBoardPlugin.CLEAR_FILTER_ACTION_ID));

        // Clear Filters restores full list
        invokeAction(actions, RecentProjectBoardPlugin.CLEAR_FILTER_ACTION_ID, null);
        assertEquals(
                List.of("m1", "m2", "a1"),
                cards(contributions.get(contributions.size() - 1).content()).stream()
                        .map(PanelView.Card::id)
                        .toList());
    }

    @Test
    void missingPinnedProjectDoesNotFabricateCardRecoversWhenReaddedAndCanBePruned() {
        final RecentFileSummary core = new RecentFileSummary(new RecentFileId("core"), "Core.cmo3");
        final RecentFileSummary temp = new RecentFileSummary(new RecentFileId("temp"), "Temp.cmo3");
        final MutableRecentFiles recentFiles = new MutableRecentFiles(List.of(core, temp));
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(recentFiles, uiHost(contributions), actions));
        plugin.enable();
        invokeAction(actions, RecentProjectBoardPlugin.PIN_ACTION_ID, UiActionEvent.text("core", "core"));

        // Core falls out of host recent list
        recentFiles.setFiles(List.of(temp));
        plugin.refresh();
        final PanelView whileMissing =
                contributions.get(contributions.size() - 1).content();
        assertEquals(
                List.of("temp"),
                cards(whileMissing).stream().map(PanelView.Card::id).toList());
        assertTrue(containsActionButton(whileMissing, RecentProjectBoardPlugin.PRUNE_PINS_ACTION_ID));
        assertEquals(List.of("core"), plugin.pinnedIds(), "pin record must be preserved for auto-recovery");

        // Core returns to host recent list -> automatically appears in Pinned section again
        recentFiles.setFiles(List.of(temp, core));
        plugin.refresh();
        final PanelView recovered = contributions.get(contributions.size() - 1).content();
        assertEquals(
                List.of("core", "temp"),
                cards(recovered).stream().map(PanelView.Card::id).toList());
        assertTrue(textWithValue(recovered, "Pinned") != null);

        // Remove again and prune explicitly
        recentFiles.setFiles(List.of(temp));
        plugin.refresh();
        invokeAction(actions, RecentProjectBoardPlugin.PRUNE_PINS_ACTION_ID, null);
        assertTrue(plugin.pinnedIds().isEmpty());
        assertFalse(containsActionButton(
                contributions.get(contributions.size() - 1).content(), RecentProjectBoardPlugin.PRUNE_PINS_ACTION_ID));
    }

    @Test
    void allThreeLayoutsRenderPinnedSectionAndFilterControlsCleanly() {
        final RecentFileSummary model = new RecentFileSummary(new RecentFileId("m1"), "Model.cmo3");
        final RecentFileSummary anim = new RecentFileSummary(new RecentFileId("a1"), "Anim.can3");
        final List<EmbeddedPanelContribution> contributions = new CopyOnWriteArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final RecentProjectBoardPlugin plugin = new RecentProjectBoardPlugin();

        plugin.init(context(new RecordingRecentFiles(List.of(model, anim)), uiHost(contributions), actions));
        plugin.enable();
        invokeAction(actions, RecentProjectBoardPlugin.PIN_ACTION_ID, UiActionEvent.text("m1", "m1"));

        for (final RecentProjectBoardPlugin.BoardLayout expected : List.of(
                RecentProjectBoardPlugin.BoardLayout.SIX,
                RecentProjectBoardPlugin.BoardLayout.ONE,
                RecentProjectBoardPlugin.BoardLayout.THREE)) {
            assertEquals(expected, plugin.layout());
            final PanelView view = contributions.get(contributions.size() - 1).content();
            final List<PanelView.Card> rendered = cards(view);
            assertEquals(
                    List.of("m1", "a1"),
                    rendered.stream().map(PanelView.Card::id).toList());
            assertTrue(containsActionButton(rendered.get(0).content(), RecentProjectBoardPlugin.PIN_ACTION_ID));
            assertTrue(containsActionButton(rendered.get(0).content(), RecentProjectBoardPlugin.DELETE_ACTION_ID));
            assertTrue(containsActionButton(rendered.get(1).content(), RecentProjectBoardPlugin.PIN_ACTION_ID));
            assertFalse(containsActionButton(rendered.get(1).content(), RecentProjectBoardPlugin.DELETE_ACTION_ID));
            plugin.cycleLayout();
        }
    }

    private static void invokeAction(
            final List<ActionRegistry.Action> actions, final String actionId, final UiActionEvent event) {
        final ActionRegistry.Action target = actions.stream()
                .filter(action -> actionId.equals(action.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Action not registered: " + actionId));
        target.handler().accept(new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.ofNullable(event);
            }
        });
    }

    private static List<PanelView.IconButton> headerIconButtons(final PanelView view) {
        final PanelView.Row controls = headerControlRow(view);
        final List<PanelView.IconButton> buttons = new ArrayList<>();
        for (PanelView control : controls.children()) {
            if (control instanceof PanelView.IconButton icon
                    && !RecentProjectBoardPlugin.CLEAR_FILTER_ACTION_ID.equals(icon.actionId())) {
                buttons.add(icon);
            }
        }
        return buttons;
    }

    private static PanelView.Row headerControlRow(final PanelView view) {
        final PanelView.Column column = assertInstanceOf(PanelView.Column.class, view);
        final PanelView.Padded header =
                assertInstanceOf(PanelView.Padded.class, column.children().get(0));
        final PanelView.SpaceBetween titleAndControls = assertInstanceOf(PanelView.SpaceBetween.class, header.child());
        final PanelView.Centered controlsCell = assertInstanceOf(PanelView.Centered.class, titleAndControls.right());
        return assertInstanceOf(PanelView.Row.class, controlsCell.child());
    }

    private static String deleteIconId(final PanelView view) {
        if (view instanceof PanelView.IconButton icon
                && RecentProjectBoardPlugin.DELETE_ACTION_ID.equals(icon.actionId())) {
            return icon.id();
        }
        if (view instanceof PanelView.Column column) {
            for (PanelView child : column.children()) {
                final String found = deleteIconIdOrNull(child);
                if (found != null) return found;
            }
        }
        if (view instanceof PanelView.Row row) {
            for (PanelView child : row.children()) {
                final String found = deleteIconIdOrNull(child);
                if (found != null) return found;
            }
        }
        if (view instanceof PanelView.Centered centered) {
            return deleteIconIdOrNull(centered.child());
        }
        if (view instanceof PanelView.SpaceBetween between) {
            final String left = deleteIconIdOrNull(between.left());
            return left != null ? left : deleteIconIdOrNull(between.right());
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            final String left = deleteIconIdOrNull(leftRow.left());
            return left != null ? left : deleteIconIdOrNull(leftRow.right());
        }
        return null;
    }

    private static String deleteIconIdOrNull(final PanelView view) {
        return deleteIconId(view);
    }

    private static int gridColumns(final PanelView view) {
        if (view instanceof PanelView.Grid grid) {
            return grid.columns();
        }
        if (view instanceof PanelView.Column column) {
            for (PanelView child : column.children()) {
                final int columns = gridColumnsOrZero(child);
                if (columns > 0) return columns;
            }
        }
        if (view instanceof PanelView.Row row) {
            for (PanelView child : row.children()) {
                final int columns = gridColumnsOrZero(child);
                if (columns > 0) return columns;
            }
        }
        if (view instanceof PanelView.Scroll scroll) {
            return gridColumnsOrZero(scroll.child());
        }
        if (view instanceof PanelView.Centered centered) {
            return gridColumnsOrZero(centered.child());
        }
        if (view instanceof PanelView.SpaceBetween between) {
            final int left = gridColumnsOrZero(between.left());
            return left > 0 ? left : gridColumnsOrZero(between.right());
        }
        if (view instanceof PanelView.Padded padded) {
            return gridColumnsOrZero(padded.child());
        }
        return 0;
    }

    private static int gridColumnsOrZero(final PanelView view) {
        return gridColumns(view);
    }

    private static boolean hasFixedCenteredPlaceholder(final PanelView view) {
        if (view instanceof PanelView.Centered centered) {
            return centered.preferredWidth() == RecentProjectBoardPlugin.IMAGE_MAX_WIDTH
                    && centered.preferredHeight() == RecentProjectBoardPlugin.IMAGE_MAX_HEIGHT;
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(RecentProjectBoardPluginTest::hasFixedCenteredPlaceholder);
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(RecentProjectBoardPluginTest::hasFixedCenteredPlaceholder);
        }
        if (view instanceof PanelView.Grid grid) {
            return grid.children().stream().anyMatch(RecentProjectBoardPluginTest::hasFixedCenteredPlaceholder);
        }
        if (view instanceof PanelView.Scroll scroll) {
            return hasFixedCenteredPlaceholder(scroll.child());
        }
        if (view instanceof PanelView.Padded padded) {
            return hasFixedCenteredPlaceholder(padded.child());
        }
        return false;
    }

    private static boolean hasCenteredText(final PanelView view, final String text) {
        if (view instanceof PanelView.Text value) {
            return value.centered() && text.equals(value.value());
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(child -> hasCenteredText(child, text));
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(child -> hasCenteredText(child, text));
        }
        if (view instanceof PanelView.Centered centered) {
            return hasCenteredText(centered.child(), text);
        }
        if (view instanceof PanelView.Padded padded) {
            return hasCenteredText(padded.child(), text);
        }
        if (view instanceof PanelView.Card card) {
            return hasCenteredText(card.content(), text);
        }
        if (view instanceof PanelView.Scroll scroll) {
            return hasCenteredText(scroll.child(), text);
        }
        if (view instanceof PanelView.Grid grid) {
            return grid.children().stream().anyMatch(child -> hasCenteredText(child, text));
        }
        if (view instanceof PanelView.SpaceBetween between) {
            return hasCenteredText(between.left(), text) || hasCenteredText(between.right(), text);
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            return hasCenteredText(leftRow.left(), text) || hasCenteredText(leftRow.right(), text);
        }
        return false;
    }

    private static PanelView.Text textWithValue(final PanelView view, final String value) {
        if (view instanceof PanelView.Text text && value.equals(text.value())) {
            return text;
        }
        if (view instanceof PanelView.Column column) {
            for (PanelView child : column.children()) {
                final PanelView.Text found = textWithValueOrNull(child, value);
                if (found != null) return found;
            }
        }
        if (view instanceof PanelView.Row row) {
            for (PanelView child : row.children()) {
                final PanelView.Text found = textWithValueOrNull(child, value);
                if (found != null) return found;
            }
        }
        if (view instanceof PanelView.Grid grid) {
            for (PanelView child : grid.children()) {
                final PanelView.Text found = textWithValueOrNull(child, value);
                if (found != null) return found;
            }
        }
        if (view instanceof PanelView.Card card) {
            return textWithValueOrNull(card.content(), value);
        }
        if (view instanceof PanelView.Scroll scroll) {
            return textWithValueOrNull(scroll.child(), value);
        }
        if (view instanceof PanelView.Centered centered) {
            return textWithValueOrNull(centered.child(), value);
        }
        if (view instanceof PanelView.SpaceBetween between) {
            final PanelView.Text left = textWithValueOrNull(between.left(), value);
            return left != null ? left : textWithValueOrNull(between.right(), value);
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            final PanelView.Text left = textWithValueOrNull(leftRow.left(), value);
            return left != null ? left : textWithValueOrNull(leftRow.right(), value);
        }
        if (view instanceof PanelView.Padded padded) {
            return textWithValueOrNull(padded.child(), value);
        }
        if (view instanceof PanelView.CollapsibleSection section) {
            for (PanelView child : section.children()) {
                final PanelView.Text found = textWithValueOrNull(child, value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static PanelView.Text textWithValueOrNull(final PanelView view, final String value) {
        return textWithValue(view, value);
    }

    private static String layoutTooltip(final PanelView view) {
        return headerIconButtons(view).stream()
                .filter(button -> RecentProjectBoardPlugin.LAYOUT_ACTION_ID.equals(button.actionId()))
                .findFirst()
                .orElseThrow()
                .tooltip();
    }

    private static List<PanelView.Card> cards(final PanelView view) {
        final List<PanelView.Card> cards = new ArrayList<>();
        collectCards(view, cards);
        return cards;
    }

    private static void collectCards(final PanelView view, final List<PanelView.Card> cards) {
        if (view instanceof PanelView.Card card) {
            cards.add(card);
            return;
        }
        if (view instanceof PanelView.Column column) {
            column.children().forEach(child -> collectCards(child, cards));
        } else if (view instanceof PanelView.Row row) {
            row.children().forEach(child -> collectCards(child, cards));
        } else if (view instanceof PanelView.Grid grid) {
            grid.children().forEach(child -> collectCards(child, cards));
        } else if (view instanceof PanelView.Scroll scroll) {
            collectCards(scroll.child(), cards);
        } else if (view instanceof PanelView.Centered centered) {
            collectCards(centered.child(), cards);
        } else if (view instanceof PanelView.CollapsibleSection section) {
            section.children().forEach(child -> collectCards(child, cards));
        } else if (view instanceof PanelView.Padded padded) {
            collectCards(padded.child(), cards);
        } else if (view instanceof PanelView.SpaceBetween between) {
            collectCards(between.left(), cards);
            collectCards(between.right(), cards);
        } else if (view instanceof PanelView.LeftRow leftRow) {
            collectCards(leftRow.left(), cards);
            collectCards(leftRow.right(), cards);
        }
    }

    private static boolean containsScaledImage(final PanelView view) {
        if (view instanceof PanelView.ScaledImage) {
            return true;
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(RecentProjectBoardPluginTest::containsScaledImage);
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(RecentProjectBoardPluginTest::containsScaledImage);
        }
        if (view instanceof PanelView.Grid grid) {
            return grid.children().stream().anyMatch(RecentProjectBoardPluginTest::containsScaledImage);
        }
        if (view instanceof PanelView.Scroll scroll) {
            return containsScaledImage(scroll.child());
        }
        if (view instanceof PanelView.Centered centered) {
            return containsScaledImage(centered.child());
        }
        if (view instanceof PanelView.CollapsibleSection section) {
            return section.children().stream().anyMatch(RecentProjectBoardPluginTest::containsScaledImage);
        }
        if (view instanceof PanelView.Padded padded) {
            return containsScaledImage(padded.child());
        }
        return false;
    }

    private static String scaledImageAltText(final PanelView view) {
        if (view instanceof PanelView.ScaledImage image) {
            return image.altText();
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream()
                    .map(RecentProjectBoardPluginTest::scaledImageAltText)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream()
                    .map(RecentProjectBoardPluginTest::scaledImageAltText)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
        if (view instanceof PanelView.Centered centered) {
            return scaledImageAltText(centered.child());
        }
        if (view instanceof PanelView.Padded padded) {
            return scaledImageAltText(padded.child());
        }
        if (view instanceof PanelView.SpaceBetween between) {
            final String left = scaledImageAltText(between.left());
            return left != null ? left : scaledImageAltText(between.right());
        }
        if (view instanceof PanelView.LeftRow leftRow) {
            final String left = scaledImageAltText(leftRow.left());
            return left != null ? left : scaledImageAltText(leftRow.right());
        }
        return null;
    }

    private static boolean containsLink(final PanelView view) {
        if (view instanceof PanelView.Link) {
            return true;
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(RecentProjectBoardPluginTest::containsLink);
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(RecentProjectBoardPluginTest::containsLink);
        }
        if (view instanceof PanelView.Grid grid) {
            return grid.children().stream().anyMatch(RecentProjectBoardPluginTest::containsLink);
        }
        if (view instanceof PanelView.Scroll scroll) {
            return containsLink(scroll.child());
        }
        if (view instanceof PanelView.Centered centered) {
            return containsLink(centered.child());
        }
        if (view instanceof PanelView.CollapsibleSection section) {
            return section.children().stream().anyMatch(RecentProjectBoardPluginTest::containsLink);
        }
        if (view instanceof PanelView.Padded padded) {
            return containsLink(padded.child());
        }
        return false;
    }

    private static List<ActionRegistry.Action> actionsMarkedOpen(final List<ActionRegistry.Action> actions) {
        return actions.stream()
                .filter(action -> RecentProjectBoardPlugin.OPEN_ACTION_ID.equals(action.id()))
                .toList();
    }

    private static PluginContext context(
            final RecentFileService recentFiles,
            final UiHostCapabilityService uiHost,
            final List<ActionRegistry.Action> actions) {
        return context(recentFiles, uiHost, actions, EditorCommandService.unavailable());
    }

    private static PluginContext context(
            final RecentFileService recentFiles,
            final UiHostCapabilityService uiHost,
            final List<ActionRegistry.Action> actions,
            final EditorCommandService commands) {
        return context(recentFiles, uiHost, actions, commands, RecentPreviewCacheService.unavailable());
    }

    private static PluginContext context(
            final RecentFileService recentFiles,
            final UiHostCapabilityService uiHost,
            final List<ActionRegistry.Action> actions,
            final EditorCommandService commands,
            final RecentPreviewCacheService previewCache) {
        return context(recentFiles, uiHost, actions, commands, previewCache, PluginStorage.unavailable());
    }

    private static PluginContext context(
            final RecentFileService recentFiles,
            final UiHostCapabilityService uiHost,
            final List<ActionRegistry.Action> actions,
            final EditorCommandService commands,
            final RecentPreviewCacheService previewCache,
            final PluginStorage storage) {
        final DisposableScope scope = new DisposableScope();
        final PluginServiceDirectory services = PluginServices.builder()
                .install(RecentFileService.class, recentFiles)
                .install(UiHostCapabilityService.class, uiHost)
                .install(EditorCommandService.class, commands)
                .install(RecentPreviewCacheService.class, previewCache)
                .build();
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "services" -> services;
                    case "logger" -> Stubs.noopLogger();
                    case "localization" -> dev.turboism.sdk.i18n.PluginLocalization.unavailable();
                    case "uiScheduler" -> new FakeDirectUiScheduler();
                    case "storage" -> storage;
                    case "disposableScope" -> scope;
                    case "actions" ->
                        (ActionRegistry) (id, action) -> {
                            actions.add(action);
                            return (Registration) () -> actions.remove(action);
                        };
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class RecordingCommands implements EditorCommandService {
        private final Set<EditorCommand> available;
        private final List<EditorCommand> executed = new CopyOnWriteArrayList<>();

        private RecordingCommands(final Set<EditorCommand> available) {
            this.available = Set.copyOf(available);
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public Set<EditorCommand> available() {
            return available;
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            executed.add(command);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class RecordingPreviewCache implements RecentPreviewCacheService {
        private final List<RecentFileId> deleted = new CopyOnWriteArrayList<>();
        private final AtomicInteger replayRequests = new AtomicInteger();
        private final Runnable onReplay;
        /** Provider outcome; {@code null} completes a successful deletion immediately. */
        private CompletionStage<Boolean> deleteOutcome;

        private RecordingPreviewCache() {
            this(() -> {});
        }

        private RecordingPreviewCache(final Runnable onReplay) {
            this.onReplay = onReplay;
        }

        @Override
        public CompletionStage<Boolean> delete(final RecentFileId id) {
            deleted.add(id);
            return deleteOutcome == null ? java.util.concurrent.CompletableFuture.completedStage(true) : deleteOutcome;
        }

        @Override
        public Registration provide(final DeletionHandler handler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Void> requestReplay() {
            replayRequests.incrementAndGet();
            onReplay.run();
            return java.util.concurrent.CompletableFuture.completedStage(null);
        }
    }

    private static final class MutableRecentFiles implements RecentFileService {
        private volatile List<RecentFileSummary> files;

        private MutableRecentFiles(final List<RecentFileSummary> files) {
            this.files = List.copyOf(files);
        }

        private void setFiles(final List<RecentFileSummary> files) {
            this.files = List.copyOf(files);
        }

        @Override
        public List<RecentFileSummary> list() {
            return files;
        }
    }

    private static final class RecordingRecentFiles implements RecentFileService {
        private final List<RecentFileSummary> files;
        private final List<RecentFileId> opened = new CopyOnWriteArrayList<>();

        private RecordingRecentFiles(final List<RecentFileSummary> files) {
            this.files = List.copyOf(files);
        }

        @Override
        public List<RecentFileSummary> list() {
            return files;
        }

        @Override
        public boolean open(final RecentFileId id) {
            opened.add(id);
            return true;
        }
    }

    private static UiHostCapabilityService uiHost(final List<EmbeddedPanelContribution> contributions) {
        return uiHost(contributions, new AtomicInteger());
    }

    private static UiHostCapabilityService uiHost(
            final List<EmbeddedPanelContribution> contributions, final AtomicInteger animationCalls) {
        return (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "contributeRecentProjectBoard", "contributeEmbeddedPanel" -> {
                        final EmbeddedPanelContribution contribution = (EmbeddedPanelContribution) args[0];
                        contributions.add(contribution);
                        yield (Registration) () -> contributions.remove(contribution);
                    }
                    case "isAvailable" -> true;
                    case "onUiHostReady" -> (Registration) () -> {};
                    case "createNewAnimationProject" -> {
                        animationCalls.incrementAndGet();
                        yield true;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });
    }
}
