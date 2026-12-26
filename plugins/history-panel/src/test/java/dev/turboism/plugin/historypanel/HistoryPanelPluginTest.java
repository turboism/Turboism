package dev.turboism.plugin.historypanel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.historypanel.service.HistoryPanelService;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.RecordingUiHost;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class HistoryPanelPluginTest {

    @Test
    void enableRegistersVerticalToolStripAndToggleShowsAndHidesPanel() {
        final RecordingContext context = new RecordingContext();
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();

        plugin.init(context);
        plugin.enable();

        assertEquals(1, context.uiHost().verticalToolbars().size());
        assertEquals(
                "history.toolstrip", context.uiHost().verticalToolbars().get(0).contributionId());
        assertEquals(0, context.uiHost().horizontalToolbars().size());
        assertEquals(0, context.uiHost().panels().size());

        // Toggle action shows the panel; it installs already floating so no
        // separate activation round-trip is needed (no docked intermediate state).
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        assertEquals(1, context.uiHost().panels().size());
        assertEquals(1, context.historyReads);
        assertTrue(context.uiHost().floatingActivations().isEmpty());
        final EmbeddedPanelContribution panel = context.uiHost().panels().get(0);
        assertEquals("history.panel", panel.id());
        assertEquals("vertical-toolbar:history.toolstrip:history", panel.placement());
        assertTrue(panel.floatingByDefault());
        assertNotNull(panel.content());

        // Toggle again hides it.
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        assertEquals(0, context.uiHost().panels().size());
    }

    @Test
    void enabledPanelRefreshesFromLifecycleEventsWithoutPolling() {
        final RecordingContext context = new RecordingContext();
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        assertEquals(1, context.uiHost().panels().size());
        final EmbeddedPanelContribution initial = context.uiHost().panels().get(0);
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                12,
                1,
                List.of(new HistoryEntry(
                        0,
                        "First",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("entry-a")),
                        Optional.empty())),
                true,
                false);

        plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));

        assertEquals(1, context.uiHost().panels().size(), "the same pane identity is re-contributed in place");
        assertTrue(
                context.uiHost().panels().get(0).content() != initial.content(),
                "the refreshed pane renders the new history projection");
    }

    @Test
    void noPanelMeansLifecycleEventsAreIgnored() {
        final RecordingContext context = new RecordingContext();
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();

        plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
        plugin.onSelectionChanged(new dev.turboism.sdk.cubism.event.SelectionChangedEvent(
                dev.turboism.sdk.cubism.service.query.SelectionSummary.empty(),
                dev.turboism.sdk.cubism.service.query.SelectionSummary.empty()));

        assertEquals(0, context.uiHost().panels().size());
    }

    @Test
    void panelSubscribesDynamicallyToAfterOnlyWhileOpenAndNeverSubscribesToBefore() {
        final RecordingContext context = new RecordingContext();
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();

        assertTrue(context.subscribedTypes.isEmpty(), "closed panel must hold zero EventBus subscriptions");

        // Open panel: subscribes only to After/selection lifecycle events (never Before)
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        assertEquals(
                List.of(
                        dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class,
                        dev.turboism.sdk.cubism.event.SelectionChangedEvent.class,
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After.class,
                        dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class),
                context.subscribedTypes);
        assertTrue(
                context.subscribedTypes.stream()
                        .noneMatch(type -> type.isAssignableFrom(
                                        dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before.class)
                                || type.isAssignableFrom(
                                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Before.class)
                                || type.isAssignableFrom(
                                        dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.Before.class)
                                || type.isAssignableFrom(
                                        dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class)),
                "HistoryPanelPlugin must never subscribe to any Before/BeforeVeto event or its parent interface");

        // Publishing HistoryLifecycleEvent.After through the EventBus refreshes the open panel
        final EmbeddedPanelContribution initial = context.uiHost().panels().get(0);
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                12,
                1,
                List.of(new HistoryEntry(
                        0,
                        "First",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("entry-a")),
                        Optional.empty())),
                true,
                false);
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));
        assertTrue(
                context.uiHost().panels().get(0).content() != initial.content(),
                "open panel must refresh via dynamic HistoryLifecycleEvent.After subscription");

        // Close panel: unsubscribes all dynamic refresh subscriptions
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        assertTrue(context.subscribedTypes.isEmpty(), "closing panel must release all EventBus subscriptions");
    }

    @Test
    void nonModelDocumentAndFileLifecycleEventsRefreshOpenPanelAndStopAfterClose() {
        final RecordingContext context = new RecordingContext();
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);

        // Switch to an animation scene document -> panel refreshes with the new document's history.
        final EmbeddedPanelContribution initial = context.uiHost().panels().get(0);
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                21,
                1,
                List.of(new HistoryEntry(
                        0,
                        "Keyframe Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("anim-entry-1")),
                        Optional.empty())),
                true,
                false);
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                        true,
                        Optional.of("scene-1"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
        final EmbeddedPanelContribution afterSwitch = context.uiHost().panels().get(0);
        assertTrue(
                afterSwitch.content() != initial.content(), "non-model SWITCH_ACTIVE must refresh open history panel");

        // Open an animation file -> panel refreshes with the new document's history.
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                22,
                1,
                List.of(new HistoryEntry(
                        0,
                        "Animation Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("anim-file-entry-1")),
                        Optional.empty())),
                true,
                false);
        final var openAnimRequest = new dev.turboism.sdk.cubism.ProjectFileOperation(
                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                dev.turboism.sdk.cubism.ProjectFileOperationType.OPEN,
                Optional.empty(),
                "AnimFile",
                Optional.empty());
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                openAnimRequest, Optional.empty(), true, Optional.empty())));
        final EmbeddedPanelContribution afterFileOpen =
                context.uiHost().panels().get(0);
        assertTrue(
                afterFileOpen.content() != afterSwitch.content(),
                "non-model file OPEN must refresh open history panel");

        // Closing the last document produces unavailable snapshot -> panel clears stale entries.
        context.historySnapshot = HistorySnapshot.unavailable();
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.CLOSE,
                        true,
                        Optional.of("image-1"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.IMAGE)));
        final EmbeddedPanelContribution afterClose = context.uiHost().panels().get(0);
        assertTrue(
                afterClose.content() != afterFileOpen.content(),
                "document CLOSE must refresh open history panel to clear stale entries");

        // Close panel -> subsequent document and file lifecycle events must not read history.
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        final int readsAfterPanelClose = context.historyReads;
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                        true,
                        Optional.of("physics-1"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.PHYSICS_SETTINGS)));
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                openAnimRequest, Optional.empty(), true, Optional.empty())));
        assertEquals(
                readsAfterPanelClose,
                context.historyReads,
                "closed panel must not react to document or file lifecycle events");
    }

    @Test
    void saveAndFailedDocumentOrFileLifecycleEventsDoNotRefreshPanel() {
        final RecordingContext context = new RecordingContext();
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);
        final int initialReads = context.historyReads;
        final EmbeddedPanelContribution initial = context.uiHost().panels().get(0);

        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                31,
                1,
                List.of(new HistoryEntry(
                        0,
                        "Unsynced",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("entry-unsynced")),
                        Optional.empty())),
                true,
                false);

        // Document SAVE and failed SWITCH_ACTIVE must not refresh.
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SAVE,
                        true,
                        Optional.of("scene-1"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                        false,
                        Optional.of("scene-2"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));

        // File SAVE and failed OPEN must not refresh.
        final var saveRequest = new dev.turboism.sdk.cubism.ProjectFileOperation(
                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                Optional.empty(),
                "AnimSave",
                Optional.empty());
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                saveRequest, Optional.empty(), true, Optional.empty())));
        final var failedOpenRequest = new dev.turboism.sdk.cubism.ProjectFileOperation(
                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                dev.turboism.sdk.cubism.ProjectFileOperationType.OPEN,
                Optional.empty(),
                "AnimFail",
                Optional.empty());
        context.eventBus()
                .publish(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                failedOpenRequest, Optional.empty(), false, Optional.of("failed"))));

        assertEquals(initialReads, context.historyReads, "SAVE and failed events must not read history");
        assertTrue(
                context.uiHost().panels().get(0).content() == initial.content(),
                "SAVE and failed events must not re-render panel");
    }

    @Test
    void entryNavigationUsesStableIdentityAndRejectsChangedSnapshotBinding() {
        final RecordingContext context = new RecordingContext();
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                11,
                2,
                List.of(
                        new HistoryEntry(
                                0,
                                "First",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("entry-a")),
                                Optional.empty()),
                        new HistoryEntry(
                                1,
                                "Second",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("entry-b")),
                                Optional.empty())),
                true,
                false);
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);

        context.actions().execute(HistoryPanelService.moveActionId("entry-a"));
        assertEquals(List.of(0), context.movePositions);

        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 7, 13, 2, context.historySnapshot.entries(), true, false);
        context.actions().execute(HistoryPanelService.moveActionId("entry-b"));
        assertEquals(List.of(0), context.movePositions, "stale binding must not move by old index");
    }

    @Test
    void distantNavigationStopsWhenTheHistoryChangesBetweenBatches() {
        final RecordingContext context = new RecordingContext();
        final List<HistoryEntry> entries = java.util.stream.IntStream.range(0, 6)
                .mapToObj(index -> new HistoryEntry(
                        index,
                        "Entry " + index,
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("entry-" + index)),
                        Optional.empty()))
                .toList();
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 7, 11, entries.size(), entries, true, false);
        context.afterMove = () -> context.historySnapshot =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 8, 1, entries.size(), entries, true, false);
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);

        context.actions().execute(HistoryPanelService.moveActionId("entry-0"));

        assertEquals(List.of(4), context.movePositions);
    }

    @Test
    void moveActionsRegisterLocalizedLabelsInsteadOfRawHostTitles() {
        final String rawJapanese =
                "\u30c7\u30d5\u30a9\u30fc\u30de\u30fb\u30b3\u30f3\u30c8\u30ed\u30fc\u30eb\u7de8\u96c6";
        final RecordingContext context = new RecordingContext();
        context.historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                11,
                1,
                List.of(new HistoryEntry(
                        0,
                        rawJapanese,
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("entry-jp")),
                        Optional.empty(),
                        dev.turboism.sdk.cubism.history.HistoryEntryDetail.labelOnly(rawJapanese))),
                true,
                false);
        final HistoryPanelPlugin plugin = new HistoryPanelPlugin();
        plugin.init(context);
        plugin.enable();
        context.actions().execute(HistoryPanelPlugin.TOGGLE_ACTION_ID);

        final var action = context.actions()
                .find(HistoryPanelService.moveActionId("entry-jp"))
                .orElseThrow();
        assertTrue(!action.label().contains(rawJapanese), "action label leaked raw Japanese: " + action.label());
        assertTrue(action.label().contains("history.entry.fallback.unmapped"), action.label());
    }

    private static final class RecordingContext extends FakePluginContext {

        private final RecordingUiHost uiHost = new RecordingUiHost();
        private final DisposableScope scope = new DisposableScope();
        private final RecordingActionRegistry actionRegistry = new RecordingActionRegistry();
        private final List<Class<?>> subscribedTypes = new ArrayList<>();
        private final dev.turboism.sdk.event.EventBus trackingEventBus;
        private HistorySnapshot historySnapshot = HistorySnapshot.unavailable();
        private int historyReads;
        private final List<Integer> movePositions = new ArrayList<>();
        private Runnable afterMove = () -> {};

        RecordingContext() {
            super(FakePluginContext.builder().localization(passThroughLocalization()));
            final dev.turboism.sdk.event.EventBus delegate = super.eventBus();
            this.trackingEventBus = new dev.turboism.sdk.event.EventBus() {
                @Override
                public <T extends dev.turboism.sdk.event.EventBus.TurboismEvent> Registration subscribe(
                        final Class<T> type, final java.util.function.Consumer<T> listener) {
                    subscribedTypes.add(type);
                    final Registration inner = delegate.subscribe(type, listener);
                    return () -> {
                        subscribedTypes.remove(type);
                        inner.close();
                    };
                }

                @Override
                public <T extends dev.turboism.sdk.event.EventBus.TurboismEvent> void publish(final T event) {
                    delegate.publish(event);
                }
            };
        }

        @Override
        public dev.turboism.sdk.event.EventBus eventBus() {
            return trackingEventBus;
        }

        @Override
        public RecordingUiHost uiHost() {
            return uiHost;
        }

        @Override
        public RecordingActionRegistry actions() {
            return actionRegistry;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public CubismFacade cubism() {
            return new CubismFacade() {
                @Override
                public dev.turboism.sdk.cubism.CubismRuntimeSnapshot runtime() {
                    return null;
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.ProjectSnapshot> activeProject() {
                    return Optional.empty();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.DocumentSnapshot> activeDocument() {
                    return Optional.empty();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.ModelSnapshot> activeModel() {
                    return Optional.empty();
                }

                @Override
                public boolean isHostPresent() {
                    return false;
                }

                @Override
                public CubismHistory history() {
                    return new CubismHistory() {
                        @Override
                        public HistorySnapshot snapshot() {
                            historyReads++;
                            return historySnapshot;
                        }

                        @Override
                        public HistoryMoveResult moveTo(
                                final long expectedGeneration, final long expectedRevision, final int position) {
                            if (historySnapshot.generation() != expectedGeneration
                                    || historySnapshot.revision() != expectedRevision) {
                                return new HistoryMoveResult(
                                        HistoryMoveResult.Outcome.REJECTED_STALE, historySnapshot, Optional.empty());
                            }
                            movePositions.add(position);
                            final HistorySnapshot moved = new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE,
                                    expectedGeneration,
                                    expectedRevision + 1,
                                    position,
                                    historySnapshot.entries(),
                                    position > 0,
                                    position < historySnapshot.entries().size());
                            historySnapshot = moved;
                            afterMove.run();
                            return new HistoryMoveResult(HistoryMoveResult.Outcome.MOVED, moved, Optional.empty());
                        }
                    };
                }
            };
        }

        @Override
        public UiScheduler uiScheduler() {
            return new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                    return () -> {};
                }
            };
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.ui.UiHostCapabilityService.class, () -> this.uiHost())
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }
}
