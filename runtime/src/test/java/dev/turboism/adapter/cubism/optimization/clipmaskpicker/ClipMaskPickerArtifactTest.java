package dev.turboism.adapter.cubism.optimization.clipmaskpicker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies {@link ClipMaskPickerTarget}, {@link ClipMaskPickerTransformer}, and
 * {@link ClipMaskPickerBridge} across every reviewed Cubism host release and synthetic runtime
 * contracts.
 */
@SwingUiTest
class ClipMaskPickerArtifactTest {

    private static final String REF_ROOT_ENV = "TURBOISM_CUBISM_REF_ROOT";
    private static final String CUBISM_JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final int ASYNC_WAIT_SECONDS = 5;
    private static final int PICKER_ROW_HEIGHT_PX = 18;
    private static final int PICKER_TREE_WIDTH_PX = 260;
    private static final int PICKER_TREE_HEIGHT_PX = 120;
    private static final int CHECKBOX_CLICK_INSET_PX = 4;
    private static final int MAX_PENDING_TASKS = 512;
    private static final int OVERFLOW_EXTRA_TASKS = 8;
    private static final int SINGLE_WORKER_BATCH_SIZE = 16;

    @Test
    @ReviewedCubismArtifactTest
    void weavesAllReviewedCubismReleasesCleanly() throws Exception {
        final String refRootValue = System.getenv(REF_ROOT_ENV);
        Assumptions.assumeTrue(refRootValue != null && !refRootValue.isBlank(), REF_ROOT_ENV + " not set");
        final Path refRoot = Path.of(refRootValue);
        Assumptions.assumeTrue(Files.isDirectory(refRoot), "Reference root missing: " + refRoot);

        final List<ClipMaskPickerTarget> targets = ClipMaskPickerTarget.all();
        assertFalse(targets.isEmpty(), "Expected reviewed ClipMaskPickerTarget entries");

        int verifiedJars = 0;
        for (final ClipMaskPickerTarget expected : targets) {
            final Path jarPath = refRoot.resolve(expected.version()).resolve(CUBISM_JAR_NAME);
            if (!Files.isRegularFile(jarPath)) {
                continue;
            }
            verifiedJars++;
            final HostArtifactDigest digest = HostArtifactDigestCache.cached(jarPath);
            final ClipMaskPickerTarget resolved =
                    ClipMaskPickerTarget.of(digest).orElseThrow();
            assertEquals(expected, resolved, "Digest target mismatch for " + expected.version());

            try (URLClassLoader loader =
                            new URLClassLoader(new URL[] {jarPath.toUri().toURL()}, null);
                    JarFile jar = new JarFile(jarPath.toFile())) {
                for (final ClipMaskPickerTarget.MethodDep dep : resolved.methodDependencies()) {
                    assertBytecodeMethodPresent(jar, dep.owner(), dep.name(), dep.descriptor(), expected.version());
                }
                for (final ClipMaskPickerTarget.FieldDep dep : resolved.fieldDependencies()) {
                    assertBytecodeFieldPresent(jar, dep.owner(), dep.name(), dep.descriptor(), expected.version());
                }

                final ClipMaskPickerTransformer transformer = new ClipMaskPickerTransformer(loader, jarPath, resolved);
                for (final String owner : resolved.rewrittenOwners()) {
                    final byte[] raw = readEntry(jar, owner + CLASS_SUFFIX);
                    final byte[] rewritten = transformer.rewrite(owner, raw);
                    assertNotNull(rewritten, "Rewrite returned null for " + expected.version() + " " + owner);
                    assertNull(transformer.failure(), "Unexpected failure for " + expected.version() + " " + owner);
                    new ClassReader(rewritten);
                }
                assertEquals(
                        ClipMaskPickerTransformer.EXPECTED_SITES,
                        transformer.sites(),
                        "Unexpected woven site count for " + expected.version());
            }
        }
        assertEquals(targets.size(), verifiedJars, "Expected every reviewed Cubism jar under " + refRoot);
    }

    @Test
    void bridgeEnablesLargeModelLoadsThumbnailsAsyncAndCleansUpOnClose() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            bridge.install();
            assertNotNull(System.getProperties().get(ClipMaskPickerBridge.TREE_INIT_SLOT_KEY));
            assertNotNull(System.getProperties().get(ClipMaskPickerBridge.ICON_SLOT_KEY));

            final CountDownLatch repainted = new CountDownLatch(1);
            final java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean();
            final JTree tree = new JTree() {
                @Override
                public boolean isShowing() {
                    return true;
                }

                @Override
                public void repaint() {
                    super.repaint();
                    if (armed.get()) {
                        repainted.countDown();
                    }
                }
            };
            assertFalse(tree.isLargeModel());

            final Object cTree = hostLoader.newCTree(tree);
            bridge.onTreeCreated(cTree);
            assertTrue(tree.isLargeModel(), "onTreeCreated must enable JTree largeModel");

            armed.set(true);
            final Object artMesh = hostLoader.newArtMeshSource();
            final AtomicReference<Object> firstIconRef = new AtomicReference<>();
            final AtomicReference<Object> immediateFieldRef = new AtomicReference<>();
            final AtomicReference<Exception> edtFailure = new AtomicReference<>();
            // Check the field on the EDT so async invokeLater writes cannot race before the assertion.
            SwingUtilities.invokeAndWait(() -> {
                try {
                    firstIconRef.set(bridge.resolveIcon16(artMesh, tree));
                    immediateFieldRef.set(hostLoader.getArtMeshIcon16Field(artMesh));
                } catch (Exception failure) {
                    edtFailure.set(failure);
                }
            });
            if (edtFailure.get() != null) {
                throw edtFailure.get();
            }
            assertNotNull(firstIconRef.get(), "Cache miss must immediately return placeholder CIcon");
            assertNull(immediateFieldRef.get(), "Cache miss must not synchronously populate icon16");

            assertTrue(repainted.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS), "Async thumbnail must trigger repaint");
            final Object populated = hostLoader.getArtMeshIcon16Field(artMesh);
            assertNotNull(populated, "Async worker must populate CArtMeshSource.icon16 on EDT");
            assertSame(populated, bridge.resolveIcon16(artMesh, tree), "Cache hit must return populated icon directly");
            assertEquals(1, hostLoader.thumbnailCalls.get(), "Thumbnail generator must run exactly once");
        }
        assertNull(System.getProperties().get(ClipMaskPickerBridge.TREE_INIT_SLOT_KEY));
        assertNull(System.getProperties().get(ClipMaskPickerBridge.ICON_SLOT_KEY));
    }

    @Test
    void thumbnailWorkersRunConcurrentlyWhenMultipleWorkersAreConfigured() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        final Object first = hostLoader.newArtMeshSource();
        final Object second = hostLoader.newArtMeshSource();
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final CountDownLatch secondGenerated = new CountDownLatch(1);
        final CountDownLatch bothGenerated = new CountDownLatch(2);
        final AtomicReference<Thread> firstThread = new AtomicReference<>();
        final AtomicReference<Thread> secondThread = new AtomicReference<>();

        hostLoader.setOnThumbnailGenerate(source -> {
            if (source == first) {
                firstThread.set(Thread.currentThread());
                firstStarted.countDown();
                try {
                    releaseFirst.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            } else if (source == second) {
                secondThread.set(Thread.currentThread());
                secondGenerated.countDown();
            }
            bothGenerated.countDown();
        });

        final JTree tree = new JTree();
        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target, 2)) {
            assertNotNull(bridge.resolveIcon16(first, tree));
            assertTrue(firstStarted.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS), "First worker must start promptly");

            assertNotNull(bridge.resolveIcon16(second, tree));
            assertTrue(
                    secondGenerated.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS),
                    "Second worker must process the second thumbnail while the first worker is blocked");
            assertNotNull(firstThread.get());
            assertNotNull(secondThread.get());
            assertFalse(
                    firstThread.get() == secondThread.get(),
                    "Concurrent thumbnails must execute on distinct worker threads");

            releaseFirst.countDown();
            assertTrue(bothGenerated.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS), "Both workers must complete");
            awaitEdtIconPopulated(hostLoader, first);
            awaitEdtIconPopulated(hostLoader, second);
            assertEquals(2, hostLoader.thumbnailCalls.get());
        }
    }

    @Test
    void singleWorkerDrainsQueuedThumbnailsWithoutLostWakeups() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        final CountDownLatch allGenerated = new CountDownLatch(SINGLE_WORKER_BATCH_SIZE);
        hostLoader.setOnThumbnailGenerate(source -> allGenerated.countDown());

        final JTree tree = new JTree();
        final List<Object> sources = new ArrayList<>(SINGLE_WORKER_BATCH_SIZE);
        for (int i = 0; i < SINGLE_WORKER_BATCH_SIZE; i++) {
            sources.add(hostLoader.newArtMeshSource());
        }

        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target, 1)) {
            for (final Object source : sources) {
                assertNotNull(bridge.resolveIcon16(source, tree));
            }
            assertTrue(
                    allGenerated.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS),
                    "Single worker must drain all queued thumbnails without lost wakeups");
            for (final Object source : sources) {
                awaitEdtIconPopulated(hostLoader, source);
            }
            assertEquals(SINGLE_WORKER_BATCH_SIZE, hostLoader.thumbnailCalls.get());
        }
    }

    @Test
    void enqueueTrimsTailBeyondMaxPendingTasksPreservesLifoOrderAndEvictsInFlightSources() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        final Object blocker = hostLoader.newArtMeshSource();
        final int totalQueued = MAX_PENDING_TASKS + OVERFLOW_EXTRA_TASKS;
        final List<Object> items = new ArrayList<>(totalQueued);
        for (int i = 0; i < totalQueued; i++) {
            items.add(hostLoader.newArtMeshSource());
        }

        final CountDownLatch blockerStarted = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final CountDownLatch keptDrained = new CountDownLatch(MAX_PENDING_TASKS);
        final CountDownLatch reEnqueuedGenerated = new CountDownLatch(1);
        final List<Object> processedOrder = Collections.synchronizedList(new ArrayList<>());
        final Object oldestDropped = items.get(0);

        hostLoader.setOnThumbnailGenerate(source -> {
            if (source == blocker) {
                blockerStarted.countDown();
                try {
                    releaseBlocker.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return;
            }
            if (source == oldestDropped) {
                reEnqueuedGenerated.countDown();
                return;
            }
            processedOrder.add(source);
            keptDrained.countDown();
        });

        final JTree tree = new JTree();
        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target, 1)) {
            bridge.resolveIcon16(blocker, tree);
            assertTrue(blockerStarted.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS), "Blocker task must start");

            for (final Object item : items) {
                bridge.resolveIcon16(item, tree);
            }

            releaseBlocker.countDown();
            assertTrue(
                    keptDrained.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS), "All 512 retained thumbnails must drain");
            awaitEdtIconPopulated(hostLoader, items.get(totalQueued - 1));

            assertEquals(MAX_PENDING_TASKS, processedOrder.size(), "Queue must retain exactly MAX_PENDING_TASKS items");
            for (int i = 0; i < MAX_PENDING_TASKS; i++) {
                assertSame(
                        items.get(totalQueued - 1 - i),
                        processedOrder.get(i),
                        "Pending queue must drain retained items in LIFO order at index " + i);
            }
            for (int i = 0; i < OVERFLOW_EXTRA_TASKS; i++) {
                assertNull(
                        hostLoader.getArtMeshIcon16Field(items.get(i)),
                        "Dropped oldest tail item " + i + " must not have been processed");
            }

            // Re-enqueue a dropped tail item to confirm its inFlightSources entry was evicted.
            assertNotNull(bridge.resolveIcon16(oldestDropped, tree));
            assertTrue(
                    reEnqueuedGenerated.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS),
                    "Dropped tail item must be re-enqueueable after inFlightSources eviction");
            awaitEdtIconPopulated(hostLoader, oldestDropped);
        }
    }

    @Test
    void closeStopsPendingWorkWithoutThrowingOrLeakingTasks() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        final Object blocker1 = hostLoader.newArtMeshSource();
        final Object blocker2 = hostLoader.newArtMeshSource();
        final Object pending = hostLoader.newArtMeshSource();
        final CountDownLatch blockersStarted = new CountDownLatch(2);
        final CountDownLatch releaseBlockers = new CountDownLatch(1);
        final AtomicBoolean pendingExecuted = new AtomicBoolean();

        hostLoader.setOnThumbnailGenerate(source -> {
            if (source == blocker1 || source == blocker2) {
                blockersStarted.countDown();
                try {
                    releaseBlockers.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return;
            }
            if (source == pending) {
                pendingExecuted.set(true);
            }
        });

        final JTree tree = new JTree();
        final ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target, 2);
        try {
            bridge.resolveIcon16(blocker1, tree);
            bridge.resolveIcon16(blocker2, tree);
            assertTrue(
                    blockersStarted.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS),
                    "Both workers must be running before close");
            bridge.resolveIcon16(pending, tree);
        } finally {
            bridge.close();
            releaseBlockers.countDown();
        }

        SwingUtilities.invokeAndWait(() -> {});
        assertFalse(pendingExecuted.get(), "Queued task must not execute after close()");
        assertNull(hostLoader.getArtMeshIcon16Field(pending), "Closed bridge must not populate pending icon");
        assertNull(bridge.resolveIcon16(pending, tree), "Post-close resolveIcon16 must fall back cleanly");
    }

    private static void awaitEdtIconPopulated(final SyntheticHostLoader hostLoader, final Object artMesh)
            throws Exception {
        final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(ASYNC_WAIT_SECONDS);
        while (System.nanoTime() < deadlineNanos) {
            SwingUtilities.invokeAndWait(() -> {});
            if (hostLoader.getArtMeshIcon16Field(artMesh) != null) {
                return;
            }
            Thread.sleep(10);
        }
        assertNotNull(hostLoader.getArtMeshIcon16Field(artMesh), "Timed out waiting for EDT to populate icon16");
    }

    @Test
    void largeModelTreePreservesRendererCheckBoxHitBoundsOnClick() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        final DefaultMutableTreeNode root = new DefaultMutableTreeNode("root");
        final DefaultMutableTreeNode item = new DefaultMutableTreeNode("ArtMesh432");
        root.add(item);

        final CheckBoxTreeRenderer renderer = new CheckBoxTreeRenderer();
        final JTree tree = new JTree(new DefaultTreeModel(root));
        tree.setCellRenderer(renderer);
        tree.setRowHeight(PICKER_ROW_HEIGHT_PX);
        tree.setRootVisible(false);
        tree.setSize(PICKER_TREE_WIDTH_PX, PICKER_TREE_HEIGHT_PX);
        tree.addNotify();
        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            tree.doLayout();
            bridge.onTreeCreated(hostLoader.newCTree(tree));
            assertTrue(tree.isLargeModel(), "onTreeCreated must enable JTree largeModel");

            // Paint once so CellRendererPane lays out the renderer and resets its bounds to (0, 0).
            final BufferedImage canvas =
                    new BufferedImage(PICKER_TREE_WIDTH_PX, PICKER_TREE_HEIGHT_PX, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D graphics = canvas.createGraphics();
            try {
                tree.paint(graphics);
            } finally {
                graphics.dispose();
            }

            final Rectangle paintedCheckBoxBounds = renderer.checkBox.getBounds();
            assertTrue(
                    paintedCheckBoxBounds.width > 0 && paintedCheckBoxBounds.height > 0,
                    "Initial paint must lay out renderer checkBox: " + paintedCheckBoxBounds);

            final TreePath rowPath = tree.getPathForRow(0);
            assertNotNull(rowPath, "Expected visible first row");
            final Rectangle rowBounds = tree.getPathBounds(rowPath);
            assertNotNull(rowBounds, "Expected non-null path bounds for first row");

            final int clickX = rowBounds.x + CHECKBOX_CLICK_INSET_PX;
            final int clickY = rowBounds.y + rowBounds.height / 2;
            final TreePath hitPath = tree.getPathForLocation(clickX, clickY);
            assertEquals(rowPath, hitPath, "getPathForLocation must resolve the clicked row");

            final Rectangle hitBounds = tree.getPathBounds(hitPath);
            assertNotNull(hitBounds, "getPathBounds must resolve bounds for the clicked row");
            final Rectangle checkBoxBounds = renderer.checkBox.getBounds();
            assertTrue(
                    checkBoxBounds.width > 0 && checkBoxBounds.height > 0,
                    "FixedHeightLayoutCache getPathBounds must not collapse renderer checkBox bounds: "
                            + checkBoxBounds);
            assertTrue(
                    checkBoxBounds.contains(clickX - hitBounds.x, clickY - hitBounds.y),
                    "CheckBox bounds " + checkBoxBounds + " must contain relative click (" + (clickX - hitBounds.x)
                            + ", " + (clickY - hitBounds.y) + ")");
        } finally {
            tree.removeNotify();
        }
    }

    @Test
    void clickingOpenerButtonWhilePopupIsOpenClosesWithoutReopening() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();
        final JButton opener = new JButton();

        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            // First click opens popup #1.
            final MouseEvent openRelease = newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED);
            bridge.handleToggleMouseEvent(openRelease);
            assertFalse(openRelease.isConsumed(), "Initial opener click must proceed");

            final Object popup1 = new Object();
            final AtomicBoolean popup1Showing = new AtomicBoolean(true);
            bridge.registerPopupForToggleTest(popup1, popup1Showing::get, () -> popup1Showing.set(false));

            // Windows order: popup deactivates and closes right before opener receives MOUSE_PRESSED.
            bridge.notifyPopupDeactivatedForToggleTest(popup1);
            popup1Showing.set(false);
            bridge.notifyPopupClosedForToggleTest(popup1);

            final MouseEvent closePress = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
            bridge.handleToggleMouseEvent(closePress);
            assertTrue(closePress.isConsumed(), "Opener press right after deactivation must not reopen popup");

            final MouseEvent closeRelease = newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED);
            bridge.handleToggleMouseEvent(closeRelease);
            assertTrue(closeRelease.isConsumed(), "Opener release paired with consumed press must be consumed");

            // Next click reopens popup #2 cleanly.
            final MouseEvent reopenPress = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
            bridge.handleToggleMouseEvent(reopenPress);
            assertFalse(reopenPress.isConsumed(), "Subsequent click after close must reopen popup");

            final MouseEvent reopenRelease = newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED);
            bridge.handleToggleMouseEvent(reopenRelease);
            assertFalse(reopenRelease.isConsumed(), "Subsequent release after close must reopen popup");

            // Alternate order: opener receives MOUSE_PRESSED while popup #2 is still showing.
            final Object popup2 = new Object();
            final AtomicBoolean popup2Showing = new AtomicBoolean(true);
            bridge.registerPopupForToggleTest(popup2, popup2Showing::get, () -> popup2Showing.set(false));

            final MouseEvent directClosePress = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
            bridge.handleToggleMouseEvent(directClosePress);
            assertTrue(directClosePress.isConsumed(), "Press while popup is showing must close and consume");
            assertFalse(popup2Showing.get(), "Press while popup is showing must dispose the active popup");

            final MouseEvent directCloseRelease = newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED);
            bridge.handleToggleMouseEvent(directCloseRelease);
            assertTrue(directCloseRelease.isConsumed(), "Release after direct close must be consumed");
        }
    }

    @Test
    void registeredPopupWindowIsEligibleForGarbageCollectionAndResetsStaleStateOnPress() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();
        final JButton opener = new JButton();

        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            bridge.install();
            bridge.handleToggleMouseEvent(newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED));

            final WeakReference<Window> popupRef = registerEphemeralPopupWindow(bridge, hostLoader);
            awaitGarbageCollection(popupRef);
            assertNull(popupRef.get(), "PopupToggleController must not strongly retain a registered popup Window");

            final MouseEvent pressAfterGc = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
            bridge.handleToggleMouseEvent(pressAfterGc);
            assertFalse(
                    pressAfterGc.isConsumed(),
                    "Press after GC cleared activePopup must reset stale state cleanly without consuming");

            // Also verify via synthetic popup token that dispose is never invoked after GC clears activePopup.
            final AtomicBoolean disposeCalled = new AtomicBoolean();
            bridge.handleToggleMouseEvent(newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED));
            final WeakReference<Object> tokenRef = registerEphemeralToggleToken(bridge, disposeCalled);
            awaitGarbageCollection(tokenRef);
            assertNull(tokenRef.get(), "PopupToggleController must not strongly retain a synthetic popup token");

            final MouseEvent pressAfterTokenGc = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
            bridge.handleToggleMouseEvent(pressAfterTokenGc);
            assertFalse(pressAfterTokenGc.isConsumed(), "Press after GC cleared token must not be consumed");
            assertFalse(disposeCalled.get(), "Press after GC cleared activePopup must not invoke dispose");
        }
    }

    @Test
    void reusedPopupWindowDoesNotAccumulateListeners() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();

        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            final JWindow popupWindow = new JWindow();
            try {
                final JTree tree = new JTree();
                popupWindow.add(tree);
                final int initialWindowListeners = popupWindow.getWindowListeners().length;
                final int initialComponentListeners = popupWindow.getComponentListeners().length;

                final Object cTree = hostLoader.newCTree(tree);
                bridge.onTreeCreated(cTree);
                bridge.onTreeCreated(cTree);
                bridge.onTreeCreated(cTree);

                assertEquals(
                        initialWindowListeners + 1,
                        popupWindow.getWindowListeners().length,
                        "Reused popup window must attach at most one window listener");
                assertEquals(
                        initialComponentListeners + 1,
                        popupWindow.getComponentListeners().length,
                        "Reused popup window must attach at most one component listener");
            } finally {
                popupWindow.dispose();
            }
        }
    }

    @Test
    void windowPopupHideClearsActiveStateWhilePreservingOpenerToggleBehavior() throws Exception {
        final SyntheticHostLoader hostLoader = new SyntheticHostLoader();
        final ClipMaskPickerTarget target =
                ClipMaskPickerTarget.forReviewedVersion("5.3.05").orElseThrow();
        final JButton opener = new JButton();

        try (ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            final JWindow popupWindow = new JWindow();
            try {
                final JTree tree = new JTree();
                popupWindow.add(tree);
                final Object cTree = hostLoader.newCTree(tree);

                // Deactivate-then-hide (without dispose) must clear activePopup while preserving toggle suppression.
                SwingUtilities.invokeAndWait(() -> {
                    popupWindow.pack();
                    popupWindow.setVisible(true);
                    bridge.handleToggleMouseEvent(newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED));
                    bridge.onTreeCreated(cTree);
                    final WindowEvent deactivated = new WindowEvent(popupWindow, WindowEvent.WINDOW_DEACTIVATED);
                    for (final WindowListener listener : popupWindow.getWindowListeners()) {
                        listener.windowDeactivated(deactivated);
                    }
                    popupWindow.setVisible(false);
                });
                // Flush queued COMPONENT_HIDDEN event on the EDT.
                SwingUtilities.invokeAndWait(() -> {});

                final MouseEvent closePress = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
                bridge.handleToggleMouseEvent(closePress);
                assertTrue(
                        closePress.isConsumed(),
                        "Opener press right after deactivate + setVisible(false) must be consumed");

                final MouseEvent closeRelease = newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED);
                bridge.handleToggleMouseEvent(closeRelease);
                assertTrue(closeRelease.isConsumed(), "Paired release after consumed close press must be consumed");

                // Programmatic hide without deactivation must clear activePopup so the next opener press reopens.
                final MouseEvent reopenPress = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
                bridge.handleToggleMouseEvent(reopenPress);
                assertFalse(reopenPress.isConsumed(), "Subsequent press after close must reopen");

                SwingUtilities.invokeAndWait(() -> {
                    popupWindow.setVisible(true);
                    bridge.handleToggleMouseEvent(newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED));
                    bridge.onTreeCreated(cTree);
                    popupWindow.setVisible(false);
                });
                SwingUtilities.invokeAndWait(() -> {});

                // Re-showing without re-registering proves componentHidden cleared activePopup itself.
                SwingUtilities.invokeAndWait(() -> popupWindow.setVisible(true));
                final MouseEvent pressAfterHide = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
                SwingUtilities.invokeAndWait(() -> bridge.handleToggleMouseEvent(pressAfterHide));
                assertFalse(
                        pressAfterHide.isConsumed(),
                        "Opener press after hiding without deactivation must not be consumed even if window re-shows");
                assertTrue(
                        popupWindow.isShowing(),
                        "Cleared activePopup must not dispose a re-shown window that was not re-registered");

                // Direct press while popup window is showing must consume and dispose it.
                SwingUtilities.invokeAndWait(() -> {
                    bridge.handleToggleMouseEvent(newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED));
                    bridge.onTreeCreated(cTree);
                });
                assertTrue(popupWindow.isShowing(), "Popup window must be showing before direct toggle close");

                final MouseEvent directClosePress = newLeftMouseEvent(opener, MouseEvent.MOUSE_PRESSED);
                SwingUtilities.invokeAndWait(() -> bridge.handleToggleMouseEvent(directClosePress));
                assertTrue(directClosePress.isConsumed(), "Press while window popup is showing must be consumed");
                assertFalse(popupWindow.isShowing(), "Press while window popup is showing must dispose the window");

                final MouseEvent directCloseRelease = newLeftMouseEvent(opener, MouseEvent.MOUSE_RELEASED);
                bridge.handleToggleMouseEvent(directCloseRelease);
                assertTrue(directCloseRelease.isConsumed(), "Release after direct window close must be consumed");
            } finally {
                SwingUtilities.invokeAndWait(popupWindow::dispose);
            }
        }
    }

    private static WeakReference<Window> registerEphemeralPopupWindow(
            final ClipMaskPickerBridge bridge, final SyntheticHostLoader hostLoader) throws Exception {
        final JWindow popupWindow = new JWindow();
        final JTree tree = new JTree();
        popupWindow.add(tree);
        bridge.onTreeCreated(hostLoader.newCTree(tree));
        return new WeakReference<>(popupWindow);
    }

    private static WeakReference<Object> registerEphemeralToggleToken(
            final ClipMaskPickerBridge bridge, final AtomicBoolean disposeCalled) {
        final Object popupToken = new Object();
        bridge.registerPopupForToggleTest(popupToken, () -> true, () -> disposeCalled.set(true));
        return new WeakReference<>(popupToken);
    }

    private static void awaitGarbageCollection(final WeakReference<?> ref) throws InterruptedException {
        for (int attempt = 0; attempt < 30 && ref.get() != null; attempt++) {
            System.gc();
            Thread.sleep(25);
        }
    }

    private static MouseEvent newLeftMouseEvent(final Component source, final int eventId) {
        return new MouseEvent(source, eventId, System.currentTimeMillis(), 0, 1, 1, 1, false, MouseEvent.BUTTON1);
    }

    private static final class CheckBoxTreeRenderer extends JPanel implements TreeCellRenderer {

        private final JCheckBox checkBox = new JCheckBox();
        private final JLabel label = new JLabel();

        CheckBoxTreeRenderer() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            checkBox.setOpaque(false);
            label.setOpaque(false);
            add(checkBox);
            add(label);
        }

        @Override
        public Component getTreeCellRendererComponent(
                final JTree tree,
                final Object value,
                final boolean selected,
                final boolean expanded,
                final boolean leaf,
                final int row,
                final boolean hasFocus) {
            label.setText(String.valueOf(value));
            return this;
        }
    }

    @Test
    @HostAppLibArtifactTest(reason = "Requires local Cubism 5.3.05 app/lib installation.")
    void realCubism5305AppLibVerifiesMembersWovenBytecodeAndBridge() throws Exception {
        final Path appLib = Path.of(
                System.getProperty("user.home"),
                ".local/share/cubism-reference/5.3.05/proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib");
        final Path cubismJar = appLib.resolve(CUBISM_JAR_NAME);
        Assumptions.assumeTrue(Files.isRegularFile(cubismJar), "Local Cubism 5.3.05 app/lib not present");

        final HostArtifactDigest digest = HostArtifactDigestCache.cached(cubismJar);
        final ClipMaskPickerTarget target = ClipMaskPickerTarget.of(digest).orElseThrow();
        final List<URL> urls = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(appLib, 2)) {
            for (final Path entry : stream.toList()) {
                if (Files.isRegularFile(entry) && entry.getFileName().toString().endsWith(".jar")) {
                    urls.add(entry.toUri().toURL());
                }
            }
        }
        try (URLClassLoader hostLoader =
                        new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
                JarFile jar = new JarFile(cubismJar.toFile());
                ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(hostLoader, target)) {
            for (final ClipMaskPickerTarget.MethodDep dep : target.methodDependencies()) {
                HostMemberVerifier.requireMethod(
                        Class.forName(dep.owner().replace('/', '.'), false, hostLoader), dep.name(), dep.descriptor());
            }
            for (final ClipMaskPickerTarget.FieldDep dep : target.fieldDependencies()) {
                HostMemberVerifier.requireField(
                        Class.forName(dep.owner().replace('/', '.'), false, hostLoader), dep.name(), dep.descriptor());
            }

            final ClipMaskPickerTransformer transformer = new ClipMaskPickerTransformer(hostLoader, cubismJar, target);
            final DefiningVerifierLoader verifierLoader = new DefiningVerifierLoader(hostLoader);
            for (final String owner : target.rewrittenOwners()) {
                final byte[] raw = readEntry(jar, owner + CLASS_SUFFIX);
                final byte[] rewritten = transformer.rewrite(owner, raw);
                assertNotNull(rewritten, "Rewrite returned null for " + owner);
                final Class<?> verified = verifierLoader.define(owner.replace('/', '.'), rewritten);
                // Force JVM bytecode verification of all methods in the woven class.
                verified.getDeclaredMethods();
            }
            assertEquals(ClipMaskPickerTransformer.EXPECTED_SITES, transformer.sites());
            bridge.install();
            assertNotNull(System.getProperties().get(ClipMaskPickerBridge.TREE_INIT_SLOT_KEY));
            assertNotNull(System.getProperties().get(ClipMaskPickerBridge.ICON_SLOT_KEY));
        }
        assertNull(System.getProperties().get(ClipMaskPickerBridge.TREE_INIT_SLOT_KEY));
        assertNull(System.getProperties().get(ClipMaskPickerBridge.ICON_SLOT_KEY));
    }

    private static final class DefiningVerifierLoader extends ClassLoader {
        DefiningVerifierLoader(final ClassLoader parent) {
            super(parent);
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            final Class<?> defined = defineClass(binaryName, bytes, 0, bytes.length);
            resolveClass(defined);
            return defined;
        }
    }

    private static void assertBytecodeMethodPresent(
            final JarFile jar, final String owner, final String name, final String descriptor, final String version)
            throws Exception {
        final Set<String> methods = new HashSet<>();
        final ClassReader reader = new ClassReader(readEntry(jar, owner + CLASS_SUFFIX));
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String mName,
                            final String mDesc,
                            final String signature,
                            final String[] exceptions) {
                        methods.add(mName + mDesc);
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        assertTrue(
                methods.contains(name + descriptor),
                "Missing method " + owner + "." + name + descriptor + " in " + version);
    }

    private static void assertBytecodeFieldPresent(
            final JarFile jar, final String owner, final String name, final String descriptor, final String version)
            throws Exception {
        final Set<String> fields = new HashSet<>();
        final ClassReader reader = new ClassReader(readEntry(jar, owner + CLASS_SUFFIX));
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String fName,
                            final String fDesc,
                            final String signature,
                            final Object value) {
                        fields.add(fName + ":" + fDesc);
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        assertTrue(
                fields.contains(name + ":" + descriptor),
                "Missing field " + owner + "." + name + ":" + descriptor + " in " + version);
    }

    private static byte[] readEntry(final JarFile jar, final String entryName) throws Exception {
        final JarEntry entry = jar.getJarEntry(entryName);
        assertNotNull(entry, "Missing JAR entry: " + entryName);
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    /** Defines minimal synthetic Cubism host types in memory for {@link ClipMaskPickerBridge} tests. */
    private static final class SyntheticHostLoader extends ClassLoader {

        final AtomicInteger thumbnailCalls = new AtomicInteger();

        SyntheticHostLoader() {
            super(ClipMaskPickerArtifactTest.class.getClassLoader());
            defineStub("com/live2d/type/ah", stubSimpleClass("com/live2d/type/ah"));
            defineStub("com/live2d/graphics/CWritableImage", stubWritableImage());
            defineStub("com/live2d/graphics/CImageResource", stubImageResource());
            defineStub(
                    "com/live2d/graphics3d/texture/GTexture",
                    stubSimpleClass("com/live2d/graphics3d/texture/GTexture"));
            defineStub("com/live2d/graphics3d/texture/GTexture2D", stubGTexture2D());
            defineStub("com/live2d/type/CIcon", stubCIcon());
            defineStub("com/live2d/type/CImageIcon", stubCImageIcon());
            defineStub("com/live2d/ui/tree/CTree", stubCTree());
            defineStub("com/live2d/cubism/doc/model/ACParameterControllableSource", stubControllableSource());
            defineStub("com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource", stubArtMeshSource());
            defineStub("com/live2d/cubism/doc/model/drawable/artMesh/e", stubThumbnailHelper());
        }

        private void defineStub(final String internalName, final byte[] bytes) {
            defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
        }

        Object newCTree(final JTree tree) throws Exception {
            final Class<?> type = loadClass("com.live2d.ui.tree.CTree");
            return type.getConstructor(JTree.class).newInstance(tree);
        }

        Object newArtMeshSource() throws Exception {
            final Class<?> helper = loadClass("com.live2d.cubism.doc.model.drawable.artMesh.e");
            helper.getField("counter").set(null, thumbnailCalls);
            final Class<?> type = loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource");
            return type.getConstructor().newInstance();
        }

        void setOnThumbnailGenerate(final Consumer<Object> hook) throws Exception {
            final Class<?> helper = loadClass("com.live2d.cubism.doc.model.drawable.artMesh.e");
            helper.getField("onGenerate").set(null, hook);
        }

        Object getArtMeshIcon16Field(final Object artMesh) throws Exception {
            final var f = artMesh.getClass().getDeclaredField("icon16");
            f.setAccessible(true);
            return f.get(artMesh);
        }

        private static byte[] stubSimpleClass(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            emitDefaultCtor(cw, "java/lang/Object");
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubWritableImage() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/graphics/CWritableImage",
                    null,
                    "java/lang/Object",
                    null);
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getJImage", "()Ljava/awt/Image;", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubImageResource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/graphics/CImageResource",
                    null,
                    "java/lang/Object",
                    null);
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor mv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getImage", "()Lcom/live2d/graphics/CWritableImage;", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubGTexture2D() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/graphics3d/texture/GTexture2D",
                    null,
                    "com/live2d/graphics3d/texture/GTexture",
                    null);
            emitDefaultCtor(cw, "com/live2d/graphics3d/texture/GTexture");
            final MethodVisitor mv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getSrcImageResource", "()Lcom/live2d/graphics/CImageResource;", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubCIcon() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/type/CIcon", null, "java/lang/Object", null);
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljavax/swing/Icon;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(1, 2);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubCImageIcon() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/type/CImageIcon", null, "com/live2d/type/CIcon", null);
            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Lcom/live2d/graphics/CWritableImage;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/live2d/type/CIcon", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(1, 2);
            ctor.visitEnd();
            final MethodVisitor filled =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getJFilledBGIcon", "()Lcom/live2d/type/ah;", null, null);
            filled.visitCode();
            filled.visitInsn(Opcodes.ACONST_NULL);
            filled.visitInsn(Opcodes.ARETURN);
            filled.visitMaxs(1, 1);
            filled.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubCTree() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/ui/tree/CTree", null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE, "jTree", "Ljavax/swing/JTree;", null, null)
                    .visitEnd();
            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljavax/swing/JTree;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/ui/tree/CTree", "jTree", "Ljavax/swing/JTree;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(2, 2);
            ctor.visitEnd();
            final MethodVisitor get =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getJTree", "()Ljavax/swing/JTree;", null, null);
            get.visitCode();
            get.visitVarInsn(Opcodes.ALOAD, 0);
            get.visitFieldInsn(Opcodes.GETFIELD, "com/live2d/ui/tree/CTree", "jTree", "Ljavax/swing/JTree;");
            get.visitInsn(Opcodes.ARETURN);
            get.visitMaxs(1, 1);
            get.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubControllableSource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    null,
                    "java/lang/Object",
                    null);
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor mv =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getIcon16", "()Lcom/live2d/type/CIcon;", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubArtMeshSource() {
            final String owner = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    owner,
                    null,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE, "icon16", "Lcom/live2d/type/CImageIcon;", null, null)
                    .visitEnd();
            emitDefaultCtor(cw, "com/live2d/cubism/doc/model/ACParameterControllableSource");
            final MethodVisitor setter =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "setIcon16", "(Lcom/live2d/type/CImageIcon;)V", null, null);
            setter.visitCode();
            setter.visitVarInsn(Opcodes.ALOAD, 0);
            setter.visitVarInsn(Opcodes.ALOAD, 1);
            setter.visitFieldInsn(Opcodes.PUTFIELD, owner, "icon16", "Lcom/live2d/type/CImageIcon;");
            setter.visitInsn(Opcodes.RETURN);
            setter.visitMaxs(2, 2);
            setter.visitEnd();
            final MethodVisitor tex = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getTexture", "()Lcom/live2d/graphics3d/texture/GTexture;", null, null);
            tex.visitCode();
            tex.visitInsn(Opcodes.ACONST_NULL);
            tex.visitInsn(Opcodes.ARETURN);
            tex.visitMaxs(1, 1);
            tex.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] stubThumbnailHelper() {
            final String owner = "com/live2d/cubism/doc/model/drawable/artMesh/e";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "a", "L" + owner + ";", null, null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                            "counter",
                            "Ljava/util/concurrent/atomic/AtomicInteger;",
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                            "onGenerate",
                            "Ljava/util/function/Consumer;",
                            null,
                            null)
                    .visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, owner);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", "()V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, owner, "a", "L" + owner + ";");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(2, 0);
            clinit.visitEnd();

            final MethodVisitor gen = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    "a",
                    "(Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource;I)"
                            + "Lcom/live2d/graphics/CWritableImage;",
                    null,
                    null);
            gen.visitCode();
            gen.visitFieldInsn(Opcodes.GETSTATIC, owner, "counter", "Ljava/util/concurrent/atomic/AtomicInteger;");
            gen.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/util/concurrent/atomic/AtomicInteger",
                    "incrementAndGet",
                    "()I",
                    false);
            gen.visitInsn(Opcodes.POP);
            gen.visitFieldInsn(Opcodes.GETSTATIC, owner, "onGenerate", "Ljava/util/function/Consumer;");
            gen.visitVarInsn(Opcodes.ASTORE, 3);
            gen.visitVarInsn(Opcodes.ALOAD, 3);
            final Label skipHook = new Label();
            gen.visitJumpInsn(Opcodes.IFNULL, skipHook);
            gen.visitVarInsn(Opcodes.ALOAD, 3);
            gen.visitVarInsn(Opcodes.ALOAD, 1);
            gen.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true);
            gen.visitLabel(skipHook);
            gen.visitTypeInsn(Opcodes.NEW, "com/live2d/graphics/CWritableImage");
            gen.visitInsn(Opcodes.DUP);
            gen.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/live2d/graphics/CWritableImage", "<init>", "()V", false);
            gen.visitInsn(Opcodes.ARETURN);
            gen.visitMaxs(2, 4);
            gen.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void emitDefaultCtor(final ClassWriter cw, final String superName) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
    }
}
