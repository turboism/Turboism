package dev.turboism.ui.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.test.ui.SwingUiTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@SwingUiTest
final class SceneTableHostOperationsTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void unsupportedArtifactAndReadFailureNeverLookupPalette() throws Exception {
        final AtomicInteger lookups = new AtomicInteger();
        final SceneTableHostOperations unsupported = new SceneTableHostOperations(
                (artifact, loader) -> SceneTableHostProfile.forArtifact(HostArtifactDigest.from(artifact))
                        .map(profile -> profile.bind(loader)),
                ignored -> {
                    lookups.incrementAndGet();
                    return null;
                });
        final Path unknown = Files.writeString(temporaryDirectory.resolve("unknown.jar"), "unknown");

        assertEquals(
                SceneTableHostOperations.State.UNSUPPORTED,
                unsupported.connect(unknown, getClass().getClassLoader()));
        flushEdt();
        assertEquals(0, lookups.get());

        final SceneTableHostOperations unreadable = new SceneTableHostOperations(
                (artifact, loader) -> SceneTableHostProfile.forArtifact(HostArtifactDigest.from(artifact))
                        .map(profile -> profile.bind(loader)),
                ignored -> {
                    lookups.incrementAndGet();
                    return null;
                });
        assertEquals(
                SceneTableHostOperations.State.FAILED,
                unreadable.connect(
                        temporaryDirectory.resolve("missing.jar"), getClass().getClassLoader()));
        flushEdt();
        assertEquals(0, lookups.get());
    }

    @Test
    void bindingFailureNeverLooksUpPaletteAndDisconnectStopsDiscovery() throws Exception {
        final AtomicInteger lookups = new AtomicInteger();
        final SceneTableHostOperations failed = new SceneTableHostOperations(
                (artifact, loader) -> {
                    throw new IllegalArgumentException("selector mismatch");
                },
                ignored -> {
                    lookups.incrementAndGet();
                    return null;
                });
        assertEquals(
                SceneTableHostOperations.State.FAILED,
                failed.connect(
                        temporaryDirectory.resolve("host.jar"), getClass().getClassLoader()));
        flushEdt();
        assertEquals(0, lookups.get());

        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final SceneTableHostOperations connecting =
                new SceneTableHostOperations((artifact, loader) -> Optional.of(profile.bind(loader)), ignored -> {
                    lookups.incrementAndGet();
                    return null;
                });
        assertEquals(
                SceneTableHostOperations.State.CONNECTING,
                connecting.connect(
                        temporaryDirectory.resolve("host.jar"), getClass().getClassLoader()));
        flushEdt();
        assertEquals(1, lookups.get(), "connect must perform a single immediate palette lookup without polling");
        connecting.disconnect();
        flushEdt();
        SwingUtilities.invokeAndWait(() -> {
            final javax.swing.JPanel host = new javax.swing.JPanel();
            host.add(fixture.table);
        });
        flushEdt();
        assertEquals(SceneTableHostOperations.State.DISCONNECTED, connecting.state());
    }

    @Test
    void attachesLazilyOnAwtComponentAddedEventWithoutPolling() throws Exception {
        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final AtomicInteger immediateLookups = new AtomicInteger();
        final SceneTableHostOperations operations =
                new SceneTableHostOperations((artifact, loader) -> Optional.of(profile.bind(loader)), ignored -> {
                    immediateLookups.incrementAndGet();
                    return null;
                });
        try {
            assertEquals(
                    SceneTableHostOperations.State.CONNECTING,
                    operations.connect(
                            temporaryDirectory.resolve("host.jar"), getClass().getClassLoader()));
            flushEdt();
            assertEquals(1, immediateLookups.get(), "connect must only perform one immediate lookup");
            assertEquals(SceneTableHostOperations.State.CONNECTING, operations.state());

            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JPanel container = new javax.swing.JPanel();
                container.add(fixture.table);
            });
            flushEdt();
            flushEdt();
            assertEquals(
                    SceneTableHostOperations.State.CONNECTED,
                    operations.state(),
                    "AWT ContainerEvent.COMPONENT_ADDED must attach the scene table without timer polling");
            assertEquals(
                    1,
                    immediateLookups.get(),
                    "local subtree match must attach without triggering full-window fallback discovery");
        } finally {
            operations.disconnect();
            flushEdt();
        }
    }

    @Test
    void unrelatedComponentEventsNeverInvokeFullWindowFallbackAndBurstPreservesRealCandidate() throws Exception {
        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final AtomicInteger fallbackLookups = new AtomicInteger();
        final SceneTableHostOperations operations =
                new SceneTableHostOperations((artifact, loader) -> Optional.of(profile.bind(loader)), ignored -> {
                    fallbackLookups.incrementAndGet();
                    return null;
                });
        final javax.swing.JFrame hostFrame = new javax.swing.JFrame("SceneHostFrame");
        try {
            SwingUtilities.invokeAndWait(() -> {
                hostFrame.setSize(320, 240);
                hostFrame.setVisible(true);
            });
            assertEquals(
                    SceneTableHostOperations.State.CONNECTING,
                    operations.connect(
                            temporaryDirectory.resolve("host.jar"), getClass().getClassLoader()));
            flushEdt();
            assertEquals(1, fallbackLookups.get(), "connect must perform a single immediate lookup");

            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JPanel unrelatedRoot = new javax.swing.JPanel();
                hostFrame.getContentPane().add(unrelatedRoot);
                for (int i = 0; i < 20; i++) {
                    final javax.swing.JPanel child = new javax.swing.JPanel();
                    child.add(new javax.swing.JLabel("unrelated-" + i));
                    unrelatedRoot.add(child);
                    child.setVisible(false);
                    child.setVisible(true);
                }
                final javax.swing.JToolTip tooltip = new javax.swing.JToolTip();
                hostFrame.getLayeredPane().add(tooltip, javax.swing.JLayeredPane.POPUP_LAYER);
                hostFrame.getLayeredPane().remove(tooltip);
            });
            flushEdt();
            flushEdt();
            assertEquals(SceneTableHostOperations.State.CONNECTING, operations.state());
            assertEquals(
                    1,
                    fallbackLookups.get(),
                    "unrelated COMPONENT_ADDED/COMPONENT_SHOWN events must never invoke full-window fallback");

            // Same EDT burst: add the real Scene table followed by an unrelated component.
            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JPanel sceneContainer = new javax.swing.JPanel();
                sceneContainer.add(fixture.table);
                hostFrame.getContentPane().add(sceneContainer);
                hostFrame.getContentPane().add(new javax.swing.JLabel("trailing-unrelated"));
            });
            flushEdt();
            flushEdt();
            assertEquals(
                    SceneTableHostOperations.State.CONNECTED,
                    operations.state(),
                    "real scene candidate in the same burst as unrelated events must still attach");
            assertEquals(
                    1, fallbackLookups.get(), "local subtree attach in burst must not invoke full-window fallback");
        } finally {
            operations.disconnect();
            SwingUtilities.invokeAndWait(hostFrame::dispose);
            flushEdt();
        }
    }

    @Test
    void windowOpenedAndDocumentSwitchTriggerBoundedWindowFallbackDiscovery() throws Exception {
        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final AtomicInteger fallbackLookups = new AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<Object> resolvedPalette =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SceneTableHostOperations operations =
                new SceneTableHostOperations((artifact, loader) -> Optional.of(profile.bind(loader)), ignored -> {
                    fallbackLookups.incrementAndGet();
                    return resolvedPalette.get();
                });
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1,
                        4,
                        ignored -> {},
                        java.time.Clock.fixed(
                                java.time.Instant.parse("2026-08-23T00:00:00Z"), java.time.ZoneOffset.UTC)),
                ignored -> {});
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler);
        final dev.turboism.sdk.plugin.Registration brokerSub = operations.attachEventBroker(broker);
        final javax.swing.JFrame popupWindow = new javax.swing.JFrame("DeferredSceneWindow");
        try {
            assertEquals(
                    SceneTableHostOperations.State.CONNECTING,
                    operations.connect(
                            temporaryDirectory.resolve("host.jar"), getClass().getClassLoader()));
            flushEdt();
            assertEquals(1, fallbackLookups.get());

            // Non-relevant lifecycle events (failed SWITCH_ACTIVE, CLOSE, or non-Animation MODEL) must not scan.
            broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    false,
                    Optional.of("doc-fail"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
            broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.CLOSE,
                    true,
                    Optional.of("doc-close"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
            broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("doc-model"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            flushEdt();
            assertEquals(
                    1,
                    fallbackLookups.get(),
                    "failed, CLOSE, or non-Animation document events must not trigger window scan");

            // Successful SWITCH_ACTIVE triggers one fallback lookup and attaches.
            resolvedPalette.set(fixture.palette);
            broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("doc-anim"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
            dev.turboism.test.concurrent.Await.condition(
                    "SWITCH_ACTIVE must trigger fallback discovery and attach",
                    () -> {
                        try {
                            flushEdt();
                        } catch (Exception ignored) {
                            // keep waiting
                        }
                        return operations.state() == SceneTableHostOperations.State.CONNECTED;
                    },
                    java.time.Duration.ofSeconds(5));
            flushEdt();
            assertEquals(2, fallbackLookups.get(), "SWITCH_ACTIVE must trigger exactly one fallback discovery");

            // Reconnect and verify WINDOW_OPENED triggers fallback discovery.
            operations.disconnect();
            flushEdt();
            resolvedPalette.set(null);
            assertEquals(
                    SceneTableHostOperations.State.CONNECTING,
                    operations.connect(
                            temporaryDirectory.resolve("host.jar"), getClass().getClassLoader()));
            flushEdt();
            assertEquals(3, fallbackLookups.get());

            resolvedPalette.set(fixture.palette);
            SwingUtilities.invokeAndWait(() -> {
                popupWindow.setSize(200, 150);
                popupWindow.setVisible(true);
            });
            flushEdt();
            flushEdt();
            assertEquals(SceneTableHostOperations.State.CONNECTED, operations.state());
            assertEquals(4, fallbackLookups.get(), "WINDOW_OPENED must trigger fallback discovery");
        } finally {
            brokerSub.close();
            operations.disconnect();
            SwingUtilities.invokeAndWait(popupWindow::dispose);
            flushEdt();
        }
    }

    @Test
    void singleClickSwitchesSceneAndFilterReconcilePreservesSelection() throws Exception {
        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final Path dummyJar = Files.writeString(temporaryDirectory.resolve("scene-fixture.jar"), "fixture");
        final SceneTableHostOperations operations = new SceneTableHostOperations(
                (artifact, loader) -> Optional.of(profile.bind(loader)), ignored -> fixture.palette);
        try {
            final SceneTableHostOperations.State initial =
                    operations.connect(dummyJar, getClass().getClassLoader());
            assertTrue(
                    initial == SceneTableHostOperations.State.CONNECTING
                            || initial == SceneTableHostOperations.State.CONNECTED,
                    "connect must enter CONNECTING or complete CONNECTED on the EDT, was " + initial);
            flushEdt();
            assertEquals(SceneTableHostOperations.State.CONNECTED, operations.state());

            operations.setManualReordering(true);
            flushEdt();

            final java.awt.Rectangle secondRowRect = fixture.table.getCellRect(1, 0, true);
            final int clickX = secondRowRect.x + secondRowRect.width / 2;
            final int clickY = secondRowRect.y + secondRowRect.height / 2;
            SwingUtilities.invokeAndWait(() -> {
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        clickX,
                        clickY,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        clickX,
                        clickY,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
            });

            assertEquals(1, fixture.table.getSelectedRow(), "single click must select the clicked scene row");
            assertEquals(
                    List.of("scene-b"),
                    fixture.switchedScenes,
                    "single click must switch scenes without requiring double click");

            operations.setSceneFilter("");
            flushEdt();
            assertEquals(1, fixture.table.getSelectedRow(), "unchanged filter reconcile must not clear selection");

            operations.setItemOrder(List.of("scene-b", "scene-a"));
            flushEdt();
            assertEquals(0, fixture.table.getSelectedRow(), "reordering must preserve selection on the active scene");
        } finally {
            operations.disconnect();
            flushEdt();
        }
    }

    @Test
    void manualDragCommitsAuthoritativeReorderWithUndoAndMarksDirty() throws Exception {
        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final Path dummyJar = Files.writeString(temporaryDirectory.resolve("scene-reorder.jar"), "fixture");
        final List<Runnable> undoCallbacks = new ArrayList<>();
        final List<String> transactionLabels = new ArrayList<>();
        final AtomicInteger dirtyCount = new AtomicInteger();

        final SceneTableHostOperations.AuthoritativeReorderCommitter fakeCommitter =
                (palette, content, docs, oldOrder, newOrder, bindings, onUndoRedo) -> {
                    transactionLabels.add("Reorder Scenes");
                    docs.clear();
                    docs.addAll(newOrder);
                    dirtyCount.incrementAndGet();
                    undoCallbacks.add(() -> {
                        docs.clear();
                        docs.addAll(oldOrder);
                        onUndoRedo.run();
                    });
                    return true;
                };

        final SceneTableHostOperations operations = new SceneTableHostOperations(
                (artifact, loader) -> Optional.of(profile.bind(loader)), ignored -> fixture.palette, fakeCommitter);
        try {
            operations.connect(dummyJar, getClass().getClassLoader());
            flushEdt();
            assertEquals(SceneTableHostOperations.State.CONNECTED, operations.state());

            operations.setManualReordering(true);
            flushEdt();

            // Drag row 1 ("scene-b") above row 0 ("scene-a").
            final java.awt.Rectangle row1 = fixture.table.getCellRect(1, 0, true);
            final java.awt.Rectangle row0 = fixture.table.getCellRect(0, 0, true);
            final int dragX = row1.x + row1.width / 2;
            SwingUtilities.invokeAndWait(() -> {
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        dragX,
                        row1.y + row1.height / 2,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_DRAGGED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        dragX,
                        row0.y + 1,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        dragX,
                        row0.y + 1,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
            });
            flushEdt();

            assertEquals(List.of("Reorder Scenes"), transactionLabels);
            assertEquals(1, dirtyCount.get(), "authoritative move must mark project dirty");
            assertEquals(
                    List.of("scene-b", "scene-a"),
                    fixture.content.docs.stream().map(d -> d.source().guid()).toList(),
                    "contentSceneDocs must reflect the committed drag order");
            assertEquals("Scene B", fixture.table.getValueAt(0, 0));
            assertEquals("Scene A", fixture.table.getValueAt(1, 0));

            // Simulate native Undo firing the registered undo/redo callback.
            SwingUtilities.invokeAndWait(() -> undoCallbacks.get(0).run());
            flushEdt();

            assertEquals(
                    List.of("scene-a", "scene-b"),
                    fixture.content.docs.stream().map(d -> d.source().guid()).toList(),
                    "undo must restore authoritative order");
            assertEquals("Scene A", fixture.table.getValueAt(0, 0));
            assertEquals("Scene B", fixture.table.getValueAt(1, 0));
        } finally {
            operations.disconnect();
            flushEdt();
        }
    }

    @Test
    void sortAndFilterStayViewOnlyWithoutMutatingContentDocsAndShowIndicator() throws Exception {
        final FakeSceneTableFixture fixture = new FakeSceneTableFixture();
        final SceneTableHostProfile profile = fixture.profile();
        final Path dummyJar = Files.writeString(temporaryDirectory.resolve("scene-view-only.jar"), "fixture");
        final AtomicInteger commitCalls = new AtomicInteger();
        final SceneTableHostOperations operations = new SceneTableHostOperations(
                (artifact, loader) -> Optional.of(profile.bind(loader)),
                ignored -> fixture.palette,
                (palette, content, docs, oldOrder, newOrder, bindings, onUndoRedo) -> {
                    commitCalls.incrementAndGet();
                    return true;
                });
        try {
            operations.connect(dummyJar, getClass().getClassLoader());
            flushEdt();
            operations.setManualReordering(true);
            flushEdt();

            assertEquals(
                    null,
                    fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_MODE_PROPERTY),
                    "unsorted and unfiltered table must not be in view-only mode");

            // Apply temporary sort.
            operations.setItemOrder(List.of("scene-b", "scene-a"));
            flushEdt();

            assertEquals(
                    List.of("scene-a", "scene-b"),
                    fixture.content.docs.stream().map(d -> d.source().guid()).toList(),
                    "temporary sort must not mutate authoritative contentSceneDocs");
            assertEquals("Scene B", fixture.table.getValueAt(0, 0));
            assertEquals(
                    Boolean.TRUE, fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_MODE_PROPERTY));
            assertEquals(
                    "sort",
                    fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_REASON_PROPERTY),
                    "view-only reason must be sort");
            assertTrue(
                    String.valueOf(fixture.table.getToolTipText())
                            .contains(SceneTableText.text(java.util.Locale.getDefault(), "view_only.badge.sort")),
                    "table tooltip must explain temporary sorted view");

            // Attempting to drag while sorted must NOT commit an authoritative move.
            final java.awt.Rectangle row1 = fixture.table.getCellRect(1, 0, true);
            final java.awt.Rectangle row0 = fixture.table.getCellRect(0, 0, true);
            final int dragX = row1.x + row1.width / 2;
            SwingUtilities.invokeAndWait(() -> {
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        dragX,
                        row1.y + row1.height / 2,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_DRAGGED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        dragX,
                        row0.y + 1,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                fixture.table.dispatchEvent(new java.awt.event.MouseEvent(
                        fixture.table,
                        java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        dragX,
                        row0.y + 1,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
            });
            flushEdt();
            assertEquals(0, commitCalls.get(), "drag reordering must be disabled while sorted");

            // Clear temporary sort -> restores authoritative order and clears view-only indicator.
            operations.setItemOrder(List.of());
            flushEdt();
            assertEquals("Scene A", fixture.table.getValueAt(0, 0));
            assertEquals(null, fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_MODE_PROPERTY));

            // Apply keyword filter -> view-only indicator active, contentSceneDocs untouched.
            operations.setSceneFilter("Scene B");
            flushEdt();
            assertEquals(1, fixture.table.getRowCount());
            assertEquals("Scene B", fixture.table.getValueAt(0, 0));
            assertEquals(
                    List.of("scene-a", "scene-b"),
                    fixture.content.docs.stream().map(d -> d.source().guid()).toList());
            assertEquals(
                    Boolean.TRUE, fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_MODE_PROPERTY));
            assertEquals(
                    "filter",
                    fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_REASON_PROPERTY),
                    "view-only reason must be filter");
            assertTrue(
                    String.valueOf(fixture.table.getToolTipText())
                            .contains(SceneTableText.text(java.util.Locale.getDefault(), "view_only.badge.filter")),
                    "table tooltip must explain temporary filtered view");

            // Clear filter -> clears view-only indicator.
            operations.setSceneFilter("");
            flushEdt();
            assertEquals(2, fixture.table.getRowCount());
            assertEquals(null, fixture.table.getClientProperty(SceneTableHostOperations.VIEW_ONLY_MODE_PROPERTY));
        } finally {
            operations.disconnect();
            flushEdt();
        }
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static final class FakeSceneTableFixture {
        private final List<Object> tableData = new ArrayList<>();
        private final List<String> switchedScenes = new ArrayList<>();
        private final javax.swing.JTable table = new javax.swing.JTable(new javax.swing.table.AbstractTableModel() {
            @Override
            public int getRowCount() {
                return tableData.size() / 3;
            }

            @Override
            public int getColumnCount() {
                return 3;
            }

            @Override
            public Object getValueAt(final int rowIndex, final int columnIndex) {
                return tableData.get(rowIndex * 3 + columnIndex);
            }
        });
        private final FakePalette palette = new FakePalette(this);
        private final FakeContent content = new FakeContent(
                List.of(new FakeSceneDoc("scene-a", "Scene A", this), new FakeSceneDoc("scene-b", "Scene B", this)));
        private final FakeCompletePack completePack = new FakeCompletePack(new FakeViewContext(content.docs.get(0)));
        private int selectedRow = -1;

        FakeSceneTableFixture() {
            table.setSize(300, 120);
            table.doLayout();
            table.addMouseListener(new FakeNativeListener(palette));
        }

        SceneTableHostProfile profile() {
            final String paletteName = FakePalette.class.getName().replace('.', '/');
            final String listenerName = FakeNativeListener.class.getName().replace('.', '/');
            final String modelingDocName = FakeModelingDoc.class.getName().replace('.', '/');
            final String sceneDocName = FakeSceneDoc.class.getName().replace('.', '/');
            final String wrapperName = FakeTableWrapper.class.getName().replace('.', '/');
            final String contentName = FakeContent.class.getName().replace('.', '/');
            final String sourceName = FakeSceneSource.class.getName().replace('.', '/');
            final String movieInfoName = FakeMovieInfo.class.getName().replace('.', '/');
            final String completePackName = FakeCompletePack.class.getName().replace('.', '/');
            final String viewContextName = FakeViewContext.class.getName().replace('.', '/');
            return new SceneTableHostProfile(
                    "test",
                    new HostArtifactDigest(0L, "0".repeat(64)),
                    List.of(
                            StaticSelector.classSelector(SceneTableHostProfile.CONTROLLER_CLASS, paletteName),
                            StaticSelector.classSelector(SceneTableHostProfile.LISTENER_CLASS, listenerName),
                            StaticSelector.classSelector(
                                    SceneTableHostProfile.MODELING_DOCUMENT_CLASS, modelingDocName),
                            StaticSelector.classSelector(SceneTableHostProfile.SCENE_DOCUMENT_CLASS, sceneDocName),
                            new StaticSelector(
                                    SceneTableHostProfile.CONTROLLER_TABLE_DATA,
                                    SceneTableHostProfile.CONTROLLER_TABLE_DATA,
                                    StaticSelector.Kind.FIELD,
                                    paletteName,
                                    "tableData",
                                    "Ljava/util/List;",
                                    0,
                                    0),
                            new StaticSelector(
                                    SceneTableHostProfile.LISTENER_PALETTE,
                                    SceneTableHostProfile.LISTENER_PALETTE,
                                    StaticSelector.Kind.FIELD,
                                    listenerName,
                                    "palette",
                                    "L" + paletteName + ";",
                                    0,
                                    0),
                            method(
                                    SceneTableHostProfile.CONTROLLER_COMPLETE_PACK,
                                    paletteName,
                                    "completePack",
                                    "()L" + completePackName + ";"),
                            method(
                                    SceneTableHostProfile.CONTROLLER_TABLE,
                                    paletteName,
                                    "tableWrapper",
                                    "()L" + wrapperName + ";"),
                            method(SceneTableHostProfile.CONTROLLER_SELECTED_ROW, paletteName, "selectedRow", "()I"),
                            method(SceneTableHostProfile.CONTROLLER_SELECT_ROW, paletteName, "selectRow", "(I)V"),
                            method(
                                    SceneTableHostProfile.CONTROLLER_SELECT_ROW_FALLBACK,
                                    paletteName,
                                    "selectRowFallback",
                                    "(I)V"),
                            method(
                                    SceneTableHostProfile.CONTROLLER_CONTENT,
                                    paletteName,
                                    "content",
                                    "()L" + contentName + ";"),
                            method(SceneTableHostProfile.TABLE_SWING, wrapperName, "jTable", "()Ljavax/swing/JTable;"),
                            method(
                                    SceneTableHostProfile.CONTENT_SCENE_DOCS,
                                    contentName,
                                    "sceneDocs",
                                    "()Ljava/util/List;"),
                            method(SceneTableHostProfile.CONTENT_FILE, contentName, "file", "()Ljava/io/File;"),
                            method(
                                    SceneTableHostProfile.DOCUMENT_SCENE_SOURCE,
                                    sceneDocName,
                                    "source",
                                    "()L" + sourceName + ";"),
                            method(SceneTableHostProfile.DOCUMENT_OPEN_SCENE, sceneDocName, "openScene", "()V"),
                            new StaticSelector(
                                    SceneTableHostProfile.DOCUMENT_SWITCH_SCENE_DEFAULT,
                                    SceneTableHostProfile.DOCUMENT_SWITCH_SCENE_DEFAULT,
                                    StaticSelector.Kind.METHOD,
                                    sceneDocName,
                                    "switchSceneDefault",
                                    "(L" + sceneDocName + ";Ljava/lang/Object;ILjava/lang/Object;)V",
                                    java.lang.reflect.Modifier.STATIC,
                                    0),
                            method(
                                    SceneTableHostProfile.SOURCE_SCENE_NAME,
                                    sourceName,
                                    "sceneName",
                                    "()Ljava/lang/String;"),
                            method(SceneTableHostProfile.SOURCE_GUID, sourceName, "guid", "()Ljava/lang/String;"),
                            method(SceneTableHostProfile.SOURCE_TAG, sourceName, "tag", "()Ljava/lang/String;"),
                            method(
                                    SceneTableHostProfile.SOURCE_MOVIE_INFO,
                                    sourceName,
                                    "movieInfo",
                                    "()L" + movieInfoName + ";"),
                            method(
                                    SceneTableHostProfile.MOVIE_INFO_DISPLAY_DURATION,
                                    movieInfoName,
                                    "displayDuration",
                                    "()I"),
                            method(
                                    SceneTableHostProfile.COMPLETE_PACK_VIEW_CONTEXT,
                                    completePackName,
                                    "viewContext",
                                    "()L" + viewContextName + ";"),
                            method(
                                    SceneTableHostProfile.VIEW_CONTEXT_DOC,
                                    viewContextName,
                                    "doc",
                                    "()Ljava/lang/Object;")));
        }

        private static StaticSelector method(
                final String alias, final String owner, final String name, final String desc) {
            return new StaticSelector(alias, alias, StaticSelector.Kind.METHOD, owner, name, desc, 0, 0);
        }
    }

    static final class FakePalette {
        final List<Object> tableData;
        private final FakeSceneTableFixture fixture;
        private final FakeTableWrapper wrapper;

        FakePalette(final FakeSceneTableFixture fixture) {
            this.fixture = fixture;
            this.tableData = fixture.tableData;
            this.wrapper = new FakeTableWrapper(fixture.table);
        }

        FakeCompletePack completePack() {
            return fixture.completePack;
        }

        FakeTableWrapper tableWrapper() {
            return wrapper;
        }

        int selectedRow() {
            return fixture.selectedRow;
        }

        void selectRow(final int row) {
            fixture.selectedRow = row;
            fixture.table.clearSelection();
            if (row >= 0 && row < fixture.table.getRowCount()) {
                fixture.table.changeSelection(row, 0, true, false);
            }
        }

        void selectRowFallback(final int row) {
            fixture.selectedRow = row;
        }

        FakeContent content() {
            return fixture.content;
        }
    }

    static final class FakeNativeListener extends java.awt.event.MouseAdapter {
        final FakePalette palette;

        FakeNativeListener(final FakePalette palette) {
            this.palette = palette;
        }
    }

    static final class FakeTableWrapper {
        private final javax.swing.JTable table;

        FakeTableWrapper(final javax.swing.JTable table) {
            this.table = table;
        }

        javax.swing.JTable jTable() {
            return table;
        }
    }

    static final class FakeContent {
        private final List<FakeSceneDoc> docs;

        FakeContent(final List<FakeSceneDoc> docs) {
            this.docs = new ArrayList<>(docs);
        }

        List<FakeSceneDoc> sceneDocs() {
            return docs;
        }

        java.io.File file() {
            return null;
        }
    }

    static final class FakeModelingDoc {}

    static final class FakeSceneDoc {
        private final FakeSceneSource source;
        private final FakeSceneTableFixture fixture;

        FakeSceneDoc(final String id, final String name, final FakeSceneTableFixture fixture) {
            this.source = new FakeSceneSource(id, name);
            this.fixture = fixture;
        }

        FakeSceneSource source() {
            return source;
        }

        void openScene() {
            fixture.switchedScenes.add(source.guid());
        }

        static void switchSceneDefault(
                final FakeSceneDoc doc, final Object progress, final int mask, final Object marker) {
            doc.fixture.switchedScenes.add(doc.source.guid());
        }
    }

    static final class FakeSceneSource {
        private final String id;
        private final String name;
        private final FakeMovieInfo movieInfo = new FakeMovieInfo();

        FakeSceneSource(final String id, final String name) {
            this.id = id;
            this.name = name;
        }

        String sceneName() {
            return name;
        }

        String guid() {
            return id;
        }

        String tag() {
            return "";
        }

        FakeMovieInfo movieInfo() {
            return movieInfo;
        }
    }

    static final class FakeMovieInfo {
        int displayDuration() {
            return 100;
        }
    }

    static final class FakeCompletePack {
        private final FakeViewContext viewContext;

        FakeCompletePack(final FakeViewContext viewContext) {
            this.viewContext = viewContext;
        }

        FakeViewContext viewContext() {
            return viewContext;
        }
    }

    static final class FakeViewContext {
        private final Object doc;

        FakeViewContext(final Object doc) {
            this.doc = doc;
        }

        Object doc() {
            return doc;
        }
    }
}
