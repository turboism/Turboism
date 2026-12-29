package dev.turboism.ui.customtree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectAction;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectHandler;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator;
import dev.turboism.ui.deformertree.RuntimeDeformerTreeCustomObjectRegistry;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import dev.turboism.ui.partstree.RuntimePartsTreeCustomObjectRegistry;
import java.awt.Color;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class CustomTreeCoreTest {

    private record TestType(
            String typeId,
            Optional<UiRasterImage> defaultIcon,
            List<CustomTreeObjectDescriptor.MenuAction<TestObject>> actions,
            TestHandler handler) {}

    private record TestObject(
            String modelGuid,
            String objectId,
            String typeId,
            String displayName,
            String statusBadge,
            String tooltip,
            Optional<UiRasterImage> iconOverride,
            CustomTreeSyntheticEntrySupport.StatusTone tone) {}

    private static final class TestEntry extends CustomTreeSyntheticEntrySupport<TestType, TestObject> {
        private TestEntry(final String pluginId, final TestObject object, final TestType type) {
            super(
                    pluginId,
                    object,
                    type,
                    object.displayName(),
                    object.statusBadge(),
                    object.iconOverride(),
                    type.defaultIcon());
        }
    }

    private interface TestHandler {
        default Optional<PanelView> buildInspectorView(final TestObject object) {
            return Optional.empty();
        }

        default void onInspectorAction(
                final TestObject object, final String actionId, final Optional<UiActionEvent> event) {}

        default void onSelected(final TestObject object) {}

        default void onActivated(final TestObject object) {}

        default void onAction(final TestObject object, final String actionId) {}

        default void onDeleteRequested(final TestObject object) {}

        default void onVisibilityToggled(final TestObject object, final boolean visible) {}

        default void onLockToggled(final TestObject object, final boolean locked) {}
    }

    private static final CustomTreeObjectDescriptor<TestType, TestObject, TestEntry> TEST_DESCRIPTOR =
            new CustomTreeObjectDescriptor<>() {
                @Override
                public String typeIdOfType(final TestType type) {
                    return type.typeId();
                }

                @Override
                public String typeIdOfObject(final TestObject object) {
                    return object.typeId();
                }

                @Override
                public String modelGuidOf(final TestObject object) {
                    return object.modelGuid();
                }

                @Override
                public String objectIdOf(final TestObject object) {
                    return object.objectId();
                }

                @Override
                public String tooltipOf(final TestObject object) {
                    return object.tooltip();
                }

                @Override
                public Optional<?> parentTargetOf(final TestObject object) {
                    return Optional.empty();
                }

                @Override
                public CustomTreeSyntheticEntrySupport.StatusTone statusToneOf(final TestObject object) {
                    return object.tone();
                }

                @Override
                public TestEntry createEntry(final String pluginId, final TestObject object, final TestType type) {
                    return new TestEntry(pluginId, object, type);
                }

                @Override
                public List<MenuAction<TestObject>> actionsOf(final TestType type) {
                    return type.actions();
                }

                @Override
                public Optional<PanelView> buildInspectorView(final TestEntry entry) {
                    return entry.type().handler().buildInspectorView(entry.object());
                }

                @Override
                public void onInspectorAction(
                        final TestEntry entry, final String actionId, final Optional<UiActionEvent> event) {
                    entry.type().handler().onInspectorAction(entry.object(), actionId, event);
                }

                @Override
                public void onSelected(final TestEntry entry) {
                    entry.type().handler().onSelected(entry.object());
                }

                @Override
                public void onActivated(final TestEntry entry) {
                    entry.type().handler().onActivated(entry.object());
                }

                @Override
                public void onAction(final TestEntry entry, final String actionId) {
                    entry.type().handler().onAction(entry.object(), actionId);
                }

                @Override
                public void onDeleteRequested(final TestEntry entry) {
                    entry.type().handler().onDeleteRequested(entry.object());
                }

                @Override
                public void onVisibilityToggled(final TestEntry entry, final boolean visible) {
                    entry.type().handler().onVisibilityToggled(entry.object(), visible);
                }

                @Override
                public void onLockToggled(final TestEntry entry, final boolean locked) {
                    entry.type().handler().onLockToggled(entry.object(), locked);
                }
            };

    @Test
    void handlesConcurrentMutationsAndMonotonicRevisions() throws Exception {
        final CustomTreeObjectCoordinator<TestType, TestObject, TestEntry> coordinator =
                new CustomTreeObjectCoordinator<>(
                        TEST_DESCRIPTOR,
                        "turboism.test.custom-objects",
                        "turboism.test.custom-object-coordinator",
                        "Test custom object type");
        final int threads = 4;
        final int objectsPerThread = 25;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                final String pluginId = "plugin-" + t;
                coordinator.registerType(
                        pluginId, new TestType("t1", Optional.empty(), List.of(), new TestHandler() {}));
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < objectsPerThread; i++) {
                        coordinator.upsertObject(
                                pluginId,
                                new TestObject(
                                        "model-A",
                                        "obj-" + i,
                                        "t1",
                                        "Item " + i,
                                        "",
                                        "",
                                        Optional.empty(),
                                        CustomTreeSyntheticEntrySupport.StatusTone.ACTIVE));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
            assertEquals(
                    threads * objectsPerThread,
                    coordinator.entriesForModel("model-A").size());
            assertTrue(coordinator.revision() >= threads + (long) threads * objectsPerThread);
            assertTrue(coordinator.hasAnyObjects());
        } finally {
            pool.shutdownNow();
            coordinator.close();
        }
        assertFalse(coordinator.hasAnyObjects());
        assertTrue(coordinator.entriesForModel("model-A").isEmpty());
    }

    @Test
    void cleansUpClosedModelsSynchronouslyViaRuntimeEventBrokerAndRebindsRefreshListeners() {
        final CustomTreeObjectCoordinator<TestType, TestObject, TestEntry> coordinator =
                new CustomTreeObjectCoordinator<>(
                        TEST_DESCRIPTOR,
                        "turboism.test.custom-objects",
                        "turboism.test.custom-object-coordinator",
                        "Test custom object type");
        final AtomicInteger refreshCount = new AtomicInteger();
        final Runnable listener = refreshCount::incrementAndGet;
        coordinator.addRefreshListener(listener);

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        coordinator.attachEventBroker(broker);

        coordinator.registerType("p1", new TestType("t1", Optional.empty(), List.of(), new TestHandler() {}));
        coordinator.upsertObject(
                "p1",
                new TestObject(
                        "model-close",
                        "o1",
                        "t1",
                        "Closing",
                        "",
                        "",
                        Optional.empty(),
                        CustomTreeSyntheticEntrySupport.StatusTone.ACTIVE));
        coordinator.upsertObject(
                "p1",
                new TestObject(
                        "model-keep",
                        "o2",
                        "t1",
                        "Keeping",
                        "",
                        "",
                        Optional.empty(),
                        CustomTreeSyntheticEntrySupport.StatusTone.ACTIVE));
        assertEquals(3, refreshCount.get());

        // Non-close and failed close events must not remove objects.
        final ProjectContentSnapshot modelSnapshot = new ProjectContentSnapshot(
                "model-close", "Model", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
        final ProjectFileOperation openOp = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.OPEN,
                Optional.of("model-close"),
                "Model",
                Optional.empty());
        broker.publishRuntimeSync(
                new ProjectFileLifecycleEvent.After(ProjectFileOperationResult.succeeded(openOp, modelSnapshot)));
        assertEquals(1, coordinator.entriesForModel("model-close").size());

        final ProjectFileOperation closeOp = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.CLOSE,
                Optional.of("model-close"),
                "Model",
                Optional.empty());
        broker.publishRuntimeSync(
                new ProjectFileLifecycleEvent.After(ProjectFileOperationResult.rejected(closeOp, modelSnapshot)));
        assertEquals(1, coordinator.entriesForModel("model-close").size());

        // Successful model close removes only the closed model synchronously.
        broker.publishRuntimeSync(
                new ProjectFileLifecycleEvent.After(ProjectFileOperationResult.succeeded(closeOp, modelSnapshot)));
        assertTrue(coordinator.entriesForModel("model-close").isEmpty());
        assertEquals(1, coordinator.entriesForModel("model-keep").size());
        assertEquals(4, refreshCount.get());

        coordinator.removeRefreshListener(listener);
        coordinator.removeModel("model-keep");
        assertEquals(4, refreshCount.get());
        coordinator.close();
    }

    @Test
    void enforcesPermissionsOperationNamesAndExactErrorMessagesOnBothRegistries() throws Exception {
        final List<String> checkedOps = new ArrayList<>();
        final PermissionChecker recordingChecker = (permission, operation) -> {
            assertEquals("turboism.ui.panel.contribute", permission);
            checkedOps.add(operation);
        };

        final DeformerTreeCustomObjectCoordinator deformerCoord = new DeformerTreeCustomObjectCoordinator();
        final DisposableScope deformerScope = new DisposableScope();
        final RuntimeDeformerTreeCustomObjectRegistry deformerReg =
                new RuntimeDeformerTreeCustomObjectRegistry("plugin-a", recordingChecker, deformerCoord, deformerScope);
        final DeformerTreeCustomObjectType dType = new DeformerTreeCustomObjectType(
                "d-type", "D Type", Optional.empty(), List.of(), new DeformerTreeCustomObjectHandler() {});
        final DeformerTreeCustomObject dObj =
                DeformerTreeCustomObject.builder("m1", "d1", "d-type", "D1").build();

        final Registration dTypeReg = deformerReg.registerType(dType);
        final IllegalStateException dupDeformer =
                assertThrows(IllegalStateException.class, () -> deformerReg.registerType(dType));
        assertTrue(dupDeformer.getMessage().startsWith("Deformer tree custom object type is already registered:"));
        deformerReg.upsertObject(dObj);
        assertEquals(1, deformerReg.listObjects("m1").size());
        assertTrue(deformerReg.removeObject("m1", "d1"));
        deformerReg.removeAllForModel("m1");
        dTypeReg.close();
        dTypeReg.close(); // idempotent
        deformerScope.close();

        final IllegalStateException closedDeformer =
                assertThrows(IllegalStateException.class, () -> deformerReg.upsertObject(dObj));
        assertEquals("Deformer tree custom object registry is closed.", closedDeformer.getMessage());
        assertFalse(deformerReg.removeObject("m1", "d1"));
        assertTrue(deformerReg.listObjects("m1").isEmpty());

        assertEquals(
                List.of(
                        "deformer-tree.custom-object.register-type",
                        "deformer-tree.custom-object.register-type",
                        "deformer-tree.custom-object.upsert",
                        "deformer-tree.custom-object.list",
                        "deformer-tree.custom-object.remove",
                        "deformer-tree.custom-object.remove-model"),
                checkedOps);

        checkedOps.clear();
        final PartsTreeCustomObjectCoordinator partsCoord = new PartsTreeCustomObjectCoordinator();
        final DisposableScope partsScope = new DisposableScope();
        final RuntimePartsTreeCustomObjectRegistry partsReg =
                new RuntimePartsTreeCustomObjectRegistry("plugin-b", recordingChecker, partsCoord, partsScope);
        final PartsTreeCustomObjectType pType = new PartsTreeCustomObjectType(
                "p-type", "P Type", Optional.empty(), List.of(), new PartsTreeCustomObjectHandler() {});
        final PartsTreeCustomObject pObj =
                PartsTreeCustomObject.builder("m1", "p1", "p-type", "P1").build();

        final IllegalStateException missingPartsType =
                assertThrows(IllegalStateException.class, () -> partsReg.upsertObject(pObj));
        assertTrue(missingPartsType.getMessage().startsWith("Parts tree custom object type must be registered first:"));
        partsReg.registerType(pType);
        partsReg.upsertObject(pObj);
        assertEquals(1, partsReg.listObjects("m1").size());
        assertTrue(partsReg.removeObject("m1", "p1"));
        partsReg.removeAllForModel("m1");
        partsScope.close();

        final IllegalStateException closedParts =
                assertThrows(IllegalStateException.class, () -> partsReg.registerType(pType));
        assertEquals("Parts tree custom object registry is closed.", closedParts.getMessage());

        assertEquals(
                List.of(
                        "parts-tree.custom-object.upsert",
                        "parts-tree.custom-object.register-type",
                        "parts-tree.custom-object.upsert",
                        "parts-tree.custom-object.list",
                        "parts-tree.custom-object.remove",
                        "parts-tree.custom-object.remove-model"),
                checkedOps);
    }

    @Test
    void convertsRasterIconsFormatsBadgesAndProvidesStatusTints() {
        assertNull(CustomTreeSyntheticEntrySupport.buildIcon((UiRasterImage) null));
        final UiRasterImage image = new UiRasterImage(2, 2, new int[] {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF});
        final Icon icon = CustomTreeSyntheticEntrySupport.buildIcon(Optional.of(image), Optional.empty());
        assertInstanceOf(ImageIcon.class, icon);
        assertEquals(2, icon.getIconWidth());
        assertEquals(2, icon.getIconHeight());

        assertEquals("Node", CustomTreeSyntheticEntrySupport.formattedLabel("Node", ""));
        assertEquals("Node [WARN]", CustomTreeSyntheticEntrySupport.formattedLabel("Node", "WARN"));
        assertEquals(
                new Color(0x63, 0xB3, 0xED),
                CustomTreeSyntheticEntrySupport.tintFor(CustomTreeSyntheticEntrySupport.StatusTone.ACTIVE));
        assertEquals(
                new Color(0xA0, 0xAE, 0xC0),
                CustomTreeSyntheticEntrySupport.tintFor(CustomTreeSyntheticEntrySupport.StatusTone.PAUSED));
        assertEquals(
                new Color(0xF6, 0xAD, 0x55),
                CustomTreeSyntheticEntrySupport.tintFor(CustomTreeSyntheticEntrySupport.StatusTone.WARNING));
        assertEquals(
                new Color(0xFC, 0x81, 0x81),
                CustomTreeSyntheticEntrySupport.tintFor(CustomTreeSyntheticEntrySupport.StatusTone.ERROR));
    }

    @Test
    void stylesRowsBuildsContextMenuAndRendersScrollableInspectorFailClosed() throws Exception {
        final AtomicReference<String> invokedMenuAction = new AtomicReference<>();
        final AtomicReference<String> invokedInspectorAction = new AtomicReference<>();
        final TestHandler handler = new TestHandler() {
            @Override
            public Optional<PanelView> buildInspectorView(final TestObject object) {
                return Optional.of(PanelView.column(
                        PanelView.text(object.displayName()),
                        PanelView.button("btn-apply", "Apply", "inspector.apply")));
            }

            @Override
            public void onInspectorAction(
                    final TestObject object, final String actionId, final Optional<UiActionEvent> event) {
                invokedInspectorAction.set(object.objectId() + ":" + actionId);
            }

            @Override
            public void onAction(final TestObject object, final String actionId) {
                if ("boom".equals(actionId)) {
                    throw new IllegalStateException("non-fatal plugin failure");
                }
                invokedMenuAction.set(object.objectId() + ":" + actionId);
            }
        };

        final List<CustomTreeObjectDescriptor.MenuAction<TestObject>> actions = List.of(
                new CustomTreeObjectDescriptor.MenuAction<>("first", "First", false, o -> true, o -> true),
                new CustomTreeObjectDescriptor.MenuAction<>("hidden", "Hidden", false, o -> false, o -> true),
                new CustomTreeObjectDescriptor.MenuAction<>(
                        "throw-vis",
                        "ThrowVis",
                        false,
                        o -> {
                            throw new RuntimeException("visible predicate boom");
                        },
                        o -> true),
                new CustomTreeObjectDescriptor.MenuAction<>("disabled-on-err", "DisabledOnErr", true, o -> true, o -> {
                    throw new RuntimeException("enabled predicate boom");
                }),
                new CustomTreeObjectDescriptor.MenuAction<>("boom", "Boom", false, o -> true, o -> true));

        final UiRasterImage iconImage = new UiRasterImage(1, 1, new int[] {0xFF112233});
        final TestType type = new TestType("t1", Optional.of(iconImage), actions, handler);
        final TestObject obj = new TestObject(
                "m1",
                "o1",
                "t1",
                "Node One",
                "OK",
                "Helpful tip",
                Optional.empty(),
                CustomTreeSyntheticEntrySupport.StatusTone.WARNING);
        final TestEntry entry = TEST_DESCRIPTOR.createEntry("p1", obj, type);

        final NativeCustomTreeBridgeSupport<TestType, TestObject, TestEntry> bridge =
                new NativeCustomTreeBridgeSupport<>(
                        TestEntry.class, TEST_DESCRIPTOR, NativeCustomTreeBridgeSupport::extractFirstNonEmptyLabel);

        SwingUtilities.invokeAndWait(() -> {
            // Container with empty icon label followed by non-empty text label.
            final JPanel panel = new JPanel();
            final JLabel emptyLabel = new JLabel();
            final JLabel textLabel = new JLabel("placeholder");
            panel.add(emptyLabel);
            panel.add(textLabel);

            assertTrue(bridge.styleSyntheticRow(panel, entry));
            assertEquals("Node One [OK]", textLabel.getText());
            assertEquals(
                    CustomTreeSyntheticEntrySupport.tintFor(CustomTreeSyntheticEntrySupport.StatusTone.WARNING),
                    textLabel.getForeground());
            assertEquals("Helpful tip", textLabel.getToolTipText());
            assertNotNull(textLabel.getIcon());

            // Context menu filtering, separator, fail-closed enabled predicate, and click dispatch.
            final JPopupMenu menu = bridge.buildContextMenu(entry);
            assertNotNull(menu);
            // Components: First, Separator, DisabledOnErr, Boom -> 4 components.
            assertEquals(4, menu.getComponentCount());
            final JMenuItem firstItem = (JMenuItem) menu.getComponent(0);
            assertTrue(firstItem.isEnabled());
            firstItem.doClick();
            assertEquals("o1:first", invokedMenuAction.get());

            assertInstanceOf(JPopupMenu.Separator.class, menu.getComponent(1));
            final JMenuItem disabledItem = (JMenuItem) menu.getComponent(2);
            assertFalse(disabledItem.isEnabled());

            // Non-fatal handler exception is swallowed.
            final JMenuItem boomItem = (JMenuItem) menu.getComponent(3);
            boomItem.doClick();
        });

        // Inspector component wraps in Scrollable viewport and dispatches action.
        final JComponent inspector = bridge.buildInspectorComponent(entry, () -> {});
        assertNotNull(inspector);
        assertInstanceOf(Scrollable.class, inspector);
        final Scrollable scrollable = (Scrollable) inspector;
        assertTrue(scrollable.getScrollableTracksViewportWidth());
        assertFalse(scrollable.getScrollableTracksViewportHeight());
        final JButton applyButton = findButton(inspector, "btn-apply");
        assertNotNull(applyButton);
        applyButton.doClick();
        assertEquals("o1:inspector.apply", invokedInspectorAction.get());

        // Fatal errors are rethrown (fail-closed, never swallowed).
        final TestType fatalType = new TestType("fatal", Optional.empty(), List.of(), new TestHandler() {
            @Override
            public void onSelected(final TestObject object) {
                throw new OutOfMemoryError("fatal");
            }
        });
        final TestEntry fatalEntry = TEST_DESCRIPTOR.createEntry("p1", obj, fatalType);
        assertThrows(OutOfMemoryError.class, () -> bridge.dispatchSelected(fatalEntry));

        // Verify DeformerTreeCustomObjectAction mapping via real descriptor.
        final DeformerTreeCustomObjectCoordinator deformerCoord = new DeformerTreeCustomObjectCoordinator();
        deformerCoord.registerType(
                "p1",
                new DeformerTreeCustomObjectType(
                        "dt",
                        "DT",
                        Optional.empty(),
                        List.of(DeformerTreeCustomObjectAction.separatedItem("a1", "Action 1")),
                        new DeformerTreeCustomObjectHandler() {}));
        deformerCoord.upsertObject(
                "p1",
                DeformerTreeCustomObject.builder("m1", "o1", "dt", "D1")
                        .status(DeformerTreeCustomObjectStatus.ERROR)
                        .build());
        assertEquals(1, deformerCoord.entriesForModel("m1").size());
        deformerCoord.close();
    }

    private static JButton findButton(final Component root, final String name) {
        if (root instanceof JButton button && name.equals(button.getName())) {
            return button;
        }
        if (root instanceof java.awt.Container container) {
            for (final Component child : container.getComponents()) {
                final JButton found = findButton(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
