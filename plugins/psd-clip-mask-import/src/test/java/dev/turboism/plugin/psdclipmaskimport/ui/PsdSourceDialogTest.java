package dev.turboism.plugin.psdclipmaskimport.ui;

import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskImportProgress;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlan;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlanner;
import dev.turboism.plugin.psdclipmaskimport.service.PsdClipMaskImportRunner;
import dev.turboism.plugin.psdclipmaskimport.service.PsdClipMaskImportService;

import dev.turboism.plugin.psdclipmaskimport.TestPluginDescriptor;
import static dev.turboism.plugin.psdclipmaskimport.PsdClipMaskImportTestFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.psd.PsdSources;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.ui.*;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.junit.jupiter.api.Test;

final class PsdSourceDialogTest {

    @Test
    void singleFileErrorsAreIsolatedAndPreserveExistingExternalPsdsAndExcludedRows() {
        var host = new RecordingHost();
        var goodLayers = RecordingHost.psdFace().layers().subList(0, 2);
        var queue = new ArrayDeque<UserFileRequestResult>();
        var goodHandle = new FakeUserFileHandle("h-good", "face.psd");
        var corruptHandle = new FakeUserFileHandle("h-corrupt", "corrupt.psd");
        queue.add(new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(goodHandle), Optional.empty()));
        queue.add(new UserFileRequestResult(
                UserFileRequestStatus.DENIED,
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.PERMISSION_DENIED, "host denied secret path"))));
        queue.add(new UserFileRequestResult(
                UserFileRequestStatus.UNAVAILABLE,
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "host unavailable detail"))));
        queue.add(
                new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(corruptHandle), Optional.empty()));

        var fileService = new ScriptedUserFileService(queue, handle -> {
            if (handle == goodHandle) {
                return CompletableFuture.completedFuture(
                        new UserFileReadResult<>(Optional.of(goodLayers), Optional.empty(), false));
            }
            return CompletableFuture.completedFuture(new UserFileReadResult<>(
                    Optional.empty(),
                    Optional.of(new UserFileError(UserFileErrorCode.IO_FAILURE, "truncated header detail")),
                    false));
        });
        var context = new FileContext(fileService);
        var progress = new TrackingProgress();
        var planner = new PsdClipMaskPlanner();

        var seenErrors = new ArrayList<String>();
        var seenDocCounts = new ArrayList<Integer>();
        var excludedRef = new PsdClipMaskPlan.SourceRef("psd-face", "clipped-b");
        var step = new int[] {0};

        var selection = PsdSourceDialog.choose(context, host.modelAccess.active(), planner, progress, (view, count) -> {
            seenErrors.add(view.errorMessage);
            seenDocCounts.add(view.documents().size());
            // Progress must never be showing while the modal source dialog is open.
            assertFalse(progress.showing, "progress must not remain showing while PsdSourceDialog is open");
            return switch (step[0]++) {
                case 0 -> {
                    view.excluded.add(excludedRef);
                    yield PsdSourceDialog.Choice.ADD; // adds good.psd
                }
                case 1 -> PsdSourceDialog.Choice.ADD; // triggers DENIED
                case 2 -> PsdSourceDialog.Choice.ADD; // triggers UNAVAILABLE
                case 3 -> PsdSourceDialog.Choice.ADD; // triggers corrupt.psd read IllegalArgumentException
                default -> {
                    assertTrue(view.excluded.contains(excludedRef), "excluded row must remain preserved");
                    assertEquals(1, count, "already-added external PSD count must be preserved");
                    view.refreshPlanForTest();
                    yield PsdSourceDialog.Choice.CONFIRM;
                }
            };
        });

        assertNotNull(selection, "confirming after isolated errors must return a valid Selection");
        assertEquals(1, selection.sources().external().size());
        assertEquals("face.psd", selection.sources().external().get(0).relativePath());
        assertFalse(selection.included().contains(excludedRef), "excluded row must stay excluded in final selection");
        assertEquals(List.of(1, 2, 2, 2, 2), seenDocCounts);

        var i18n = context.localization();
        assertNull(seenErrors.get(0));
        assertNull(seenErrors.get(1));
        assertEquals(i18n.text("psd.clip-mask-import.sources.error.denied"), seenErrors.get(2));
        assertEquals(i18n.text("psd.clip-mask-import.sources.error.unavailable"), seenErrors.get(3));
        assertEquals(i18n.format("psd.clip-mask-import.sources.error.read", "corrupt.psd"), seenErrors.get(4));
        for (var err : seenErrors) {
            if (err != null) {
                assertFalse(err.contains("secret path"), "raw host error must never appear: " + err);
                assertFalse(err.contains("truncated header detail"), "raw error must never appear: " + err);
            }
        }
        assertEquals(2, progress.showCalls, "progress should be shown only during the 2 GRANTED file reads");
        assertEquals(2, progress.hideCalls, "progress must be hidden before re-opening modal dialog");
    }

    @Test
    void headlessNullDialogFactoryReturnsCloseWithoutThrowing() {
        var host = new RecordingHost();
        var planner = new PsdClipMaskPlanner();
        var model = host.modelAccess.active();
        var drawables = model.drawables().all();
        var docs = model.psdDocuments();
        var state = PsdClipMaskPlanner.snapshot(docs, drawables);
        try (var thumbnails = new PsdThumbnails(drawables)) {
            var view = new PsdSourceDialog.View(
                    host.context.localization(),
                    docs,
                    new HashSet<>(),
                    new HashSet<>(),
                    planner,
                    state,
                    thumbnails,
                    null,
                    (owner, title, modal) -> null);
            assertEquals(PsdSourceDialog.Choice.CLOSE, view.show(0));
        }
    }

    @Test
    void dialogProvidesCancelButtonEscapeBindingEmptyStateAndInlineErrorBanner() throws Exception {
        var host = new RecordingHost();
        var planner = new PsdClipMaskPlanner();
        var i18n = host.context.localization();
        var drawables = host.modelAccess.active().drawables().all();

        SwingUtilities.invokeAndWait(() -> {
            // 1. Empty documents + inline error banner
            var emptyState = PsdClipMaskPlanner.snapshot(List.of(), drawables);
            try (var thumbnails = new PsdThumbnails(drawables)) {
                var errorText = i18n.text("psd.clip-mask-import.sources.error.denied");
                var view = new PsdSourceDialog.View(
                        i18n,
                        List.of(),
                        new HashSet<>(),
                        new HashSet<>(),
                        planner,
                        emptyState,
                        thumbnails,
                        errorText,
                        TurboismWindowFactory::dialog);
                var dialog = view.buildDialog(0);
                assertNotNull(dialog, "dialog should be created under Xvfb");
                try {
                    assertTrue(dialog.isModal());
                    var emptyLabel = findByName(dialog, "psd-sources-empty", JLabel.class);
                    assertNotNull(emptyLabel, "empty state label must be rendered when documents is empty");
                    assertEquals(i18n.text("psd.clip-mask-import.sources.empty"), emptyLabel.getText());

                    var errorLabel = findByName(dialog, "psd-sources-error", JLabel.class);
                    assertNotNull(errorLabel, "inline error banner must be rendered when errorMessage is present");
                    assertEquals(errorText, errorLabel.getText());

                    var confirm = findByName(dialog, "psd-sources-confirm", JButton.class);
                    assertNotNull(confirm);
                    assertFalse(confirm.isEnabled(), "confirm must be disabled when plan is empty");

                    var cancel = findByName(dialog, "psd-sources-cancel", JButton.class);
                    assertNotNull(cancel, "Cancel button must be present");
                    assertEquals(i18n.text("psd.clip-mask-import.sources.cancel"), cancel.getText());
                    cancel.doClick();
                    assertEquals(PsdSourceDialog.Choice.CLOSE, view.currentChoice());
                } finally {
                    dialog.dispose();
                }
            }

            // 2. Escape key binding closes dialog with CLOSE
            var docs = host.modelAccess.active().psdDocuments();
            var state = PsdClipMaskPlanner.snapshot(docs, drawables);
            try (var thumbnails = new PsdThumbnails(drawables)) {
                var view = new PsdSourceDialog.View(
                        i18n,
                        docs,
                        new HashSet<>(),
                        new HashSet<>(),
                        planner,
                        state,
                        thumbnails,
                        null,
                        TurboismWindowFactory::dialog);
                var dialog = view.buildDialog(0);
                assertNotNull(dialog);
                try {
                    var key = dialog.getRootPane()
                            .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                            .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                    assertNotNull(key, "Escape key must be bound in WHEN_IN_FOCUSED_WINDOW");
                    var action = dialog.getRootPane().getActionMap().get(key);
                    assertNotNull(action);
                    action.actionPerformed(new ActionEvent(dialog.getRootPane(), ActionEvent.ACTION_PERFORMED, "esc"));
                    assertEquals(PsdSourceDialog.Choice.CLOSE, view.currentChoice());
                } finally {
                    dialog.dispose();
                }
            }
        });
    }

    @Test
    void progressDialogCancelButtonAndWindowCloseTriggerCancellation() throws Exception {
        var i18n = new FakeLocalization();
        var title = i18n.text("psd.clip-mask-import.progress.title");
        var cancelLabel = i18n.text("psd.clip-mask-import.progress.cancel");

        // 1. Cancel button click
        try (var progress = new PsdClipMaskImportProgressDialog(i18n)) {
            assertFalse(progress.cancellationRequested());
            progress.applying();
            progress.show();
            SwingUtilities.invokeAndWait(() -> {
                var dialog = findShowingDialog(title);
                assertNotNull(dialog, "progress dialog should be showing after show()");
                var cancelButton = findButtonByText(dialog, cancelLabel);
                assertNotNull(cancelButton, "progress dialog must include localized Cancel button");
                cancelButton.doClick();
            });
            assertTrue(progress.cancellationRequested(), "clicking Cancel must set cancellationRequested()");
        }

        // 2. Window close event
        try (var progress = new PsdClipMaskImportProgressDialog(i18n)) {
            assertFalse(progress.cancellationRequested());
            progress.applying();
            progress.show();
            SwingUtilities.invokeAndWait(() -> {
                var dialog = findShowingDialog(title);
                assertNotNull(dialog);
                dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
            });
            assertTrue(
                    progress.cancellationRequested(), "closing the progress window must set cancellationRequested()");
        }
    }

    @Test
    void serviceCancelsSafelyWithZeroWritesAndPostsLocalizedNotification() {
        var host = new RecordingHost();
        var service = service(host);
        var cancelled = new AtomicBoolean();
        var progress = new PsdClipMaskImportProgress() {
            int showCount;

            @Override
            public void show() {
                showCount++;
                cancelled.set(true);
            }

            @Override
            public void preparing() {}

            @Override
            public void awaitingConfirmation() {}

            @Override
            public void applying() {}

            @Override
            public void focus() {}

            @Override
            public boolean cancellationRequested() {
                return cancelled.get();
            }

            @Override
            public void close() {}
        };

        var result = service.importClipMasks(progress, new PsdSources(Set.of(), List.of()));

        assertEquals(PsdClipMaskImportService.ImportOutcome.CANCELLED, result.outcome());
        assertEquals(1, progress.showCount, "progress.show() must be called on demand for applying stage");
        assertTrue(host.batches.isEmpty(), "cancelled import must never call replaceArtMeshClipMasks");
        assertFalse(host.ui.notifications.isEmpty(), "cancellation must post a localized status notification");
        var notification = host.ui.notifications.get(0);
        assertEquals("psd.clip-mask-import.cancelled", notification.id());
        assertEquals("WARNING", notification.severity());
    }

    @Test
    void thumbnailsLoadEventDrivenWithoutTimersAndDetachOnClose() throws Exception {
        var loaded = new CountDownLatch(1);
        var repainted = new CountDownLatch(1);
        var drawables = List.<Drawable>of(new DrawableWithThumbnail(TARGET_A, loaded));
        var rows = PsdRelationshipRows.rows(RecordingHost.psdFace());
        var i18n = new FakeLocalization();

        var frameRef = new AtomicReference<JFrame>();
        var listRef = new AtomicReference<PsdRelationshipList>();
        var scrollRef = new AtomicReference<JScrollPane>();
        var thumbnails = new PsdThumbnails(drawables);
        try {
            SwingUtilities.invokeAndWait(() -> {
                var list = new PsdRelationshipList(rows, i18n, new HashSet<>(), () -> {}, thumbnails);
                var scroll = new JScrollPane();
                var viewport = new JViewport() {
                    @Override
                    public void repaint() {
                        super.repaint();
                        if (loaded.getCount() == 0) repainted.countDown();
                    }
                };
                viewport.setView(list);
                scroll.setViewport(viewport);
                thumbnails.attach(scroll.getViewport());
                var frame = new JFrame("thumb-test");
                frame.setContentPane(scroll);
                frame.setSize(700, 300);
                frame.setVisible(true);
                frameRef.set(frame);
                listRef.set(list);
                scrollRef.set(scroll);
                thumbnails.icon(List.of(TARGET_A), list, 0);
            });

            assertTrue(loaded.await(3, TimeUnit.SECONDS), "thumbnail should load asynchronously on worker");
            assertTrue(repainted.await(3, TimeUnit.SECONDS), "viewport should receive coalesced repaint");
            SwingUtilities.invokeAndWait(() -> {
                var icon = thumbnails.icon(List.of(TARGET_A), listRef.get(), 0);
                assertNotNull(icon, "loaded thumbnail should be cached and returned on subsequent render");
            });
            int listenersBeforeClose = scrollRef.get().getViewport().getChangeListeners().length;
            thumbnails.close();
            int listenersAfterClose = scrollRef.get().getViewport().getChangeListeners().length;
            assertTrue(listenersAfterClose < listenersBeforeClose, "close() must detach viewport ChangeListener");
        } finally {
            thumbnails.close();
            var frame = frameRef.get();
            if (frame != null) {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
        }
    }

    @Test
    void allSixMessageCatalogsMatchBaselineKeys() throws IOException {
        Set<String> baseline = new TreeSet<>();
        try (InputStream stream =
                getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertNotNull(stream);
            for (String line : new String(stream.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) baseline.add(trimmed);
            }
        }
        for (String name : List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties")) {
            Properties props = new Properties();
            try (InputStream stream =
                    getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/" + name)) {
                assertNotNull(stream, "missing " + name);
                props.load(new java.io.InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            Set<String> keys = new TreeSet<>(props.stringPropertyNames());
            assertEquals(baseline, keys, "key mismatch in " + name);
        }
    }

    private static <T extends Component> T findByName(Container root, String name, Class<T> type) {
        if (type.isInstance(root) && name.equals(root.getName())) return type.cast(root);
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && name.equals(child.getName())) return type.cast(child);
            if (child instanceof Container container) {
                T found = findByName(container, name, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JDialog findShowingDialog(String title) {
        for (Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())) {
                return dialog;
            }
        }
        return null;
    }

    private static JButton findButtonByText(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && text.equals(button.getText())) return button;
            if (child instanceof Container container) {
                JButton found = findButtonByText(container, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static final class TrackingProgress implements PsdClipMaskImportProgress {
        boolean showing;
        int showCalls;
        int hideCalls;

        @Override
        public void show() {
            showing = true;
            showCalls++;
        }

        @Override
        public void hide() {
            showing = false;
            hideCalls++;
        }

        @Override
        public void preparing() {}

        @Override
        public void awaitingConfirmation() {}

        @Override
        public void applying() {}

        @Override
        public void focus() {}

        @Override
        public boolean cancellationRequested() {
            return false;
        }

        @Override
        public void close() {
            showing = false;
        }
    }

    private static final class FileContext extends dev.turboism.test.plugin.FakePluginContext {
        private final UserFileAccessService userFiles;
        private final dev.turboism.sdk.i18n.PluginLocalization localization = utf8Localization();

        FileContext(UserFileAccessService userFiles) {
            super(dev.turboism.test.plugin.FakePluginContext.builder().descriptor(new TestPluginDescriptor()));
            this.userFiles = userFiles;
        }

        @Override
        public dev.turboism.sdk.i18n.PluginLocalization localization() {
            return localization;
        }

        @Override
        public UserFileAccessService userFiles() {
            return userFiles;
        }

        private static dev.turboism.sdk.i18n.PluginLocalization utf8Localization() {
            var values = new LinkedHashMap<String, String>();
            try (InputStream stream = PsdSourceDialogTest.class
                    .getClassLoader()
                    .getResourceAsStream("META-INF/turboism/i18n/messages.properties")) {
                var properties = new Properties();
                properties.load(new java.io.InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8));
                properties.forEach((key, value) -> values.put((String) key, (String) value));
            } catch (IOException failure) {
                throw new IllegalStateException(failure);
            }
            return new dev.turboism.sdk.i18n.PluginLocalization() {
                @Override
                public Locale locale() {
                    return Locale.ENGLISH;
                }

                @Override
                public String text(String key) {
                    return values.getOrDefault(key, key);
                }

                @Override
                public String format(String key, Object... arguments) {
                    return new java.text.MessageFormat(values.getOrDefault(key, key), Locale.ENGLISH).format(arguments);
                }

                @Override
                public boolean contains(String key) {
                    return values.containsKey(key);
                }
            };
        }
    }

    private static final class ScriptedUserFileService implements UserFileAccessService {
        private final Queue<UserFileRequestResult> requests;
        private final java.util.function.Function<
                        UserFileHandle, CompletionStage<UserFileReadResult<List<PsdLayerSnapshot>>>>
                psdReader;

        ScriptedUserFileService(
                Queue<UserFileRequestResult> requests,
                java.util.function.Function<UserFileHandle, CompletionStage<UserFileReadResult<List<PsdLayerSnapshot>>>>
                        psdReader) {
            this.requests = requests;
            this.psdReader = psdReader;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(UserFileRequest request) {
            return CompletableFuture.completedFuture(requests.remove());
        }

        @Override
        public CompletionStage<UserFileReadResult<List<PsdLayerSnapshot>>> readPsdLayers(UserFileHandle handle) {
            return psdReader.apply(handle);
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(UserFileHandle handle, int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(UserFileHandle handle, int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(UserFileHandle handle, String content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(UserFileHandle handle, byte[] content) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeUserFileHandle implements UserFileHandle {
        private final String id;
        private final String displayName;
        private UserFileHandleState state = UserFileHandleState.ACTIVE;

        FakeUserFileHandle(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String displayName() {
            return displayName;
        }

        @Override
        public UserFileMode mode() {
            return UserFileMode.READ;
        }

        @Override
        public UserFileLifetime lifetime() {
            return UserFileLifetime.ONE_OPERATION;
        }

        @Override
        public UserFileHandleState state() {
            return state;
        }

        @Override
        public void revoke() {
            state = UserFileHandleState.REVOKED;
        }

        @Override
        public void close() {
            state = UserFileHandleState.CLOSED;
        }
    }

    private static final class DrawableWithThumbnail implements Drawable {
        private final Drawable delegate;
        private final CountDownLatch loaded;

        DrawableWithThumbnail(dev.turboism.sdk.cubism.id.ArtMeshId id, CountDownLatch loaded) {
            this.delegate = drawable(id, List.of(), Map.of());
            this.loaded = loaded;
        }

        @Override
        public Optional<TexturePixels> textureThumbnail() {
            loaded.countDown();
            return Optional.of(new TexturePixels(2, 2, new int[] {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF}));
        }

        @Override
        public dev.turboism.sdk.cubism.id.ArtMeshId id() {
            return delegate.id();
        }

        @Override
        public byte constantFlag() {
            return delegate.constantFlag();
        }

        @Override
        public byte dynamicFlag() {
            return delegate.dynamicFlag();
        }

        @Override
        public dev.turboism.sdk.cubism.model.BlendMode blendMode() {
            return delegate.blendMode();
        }

        @Override
        public int textureIndex() {
            return delegate.textureIndex();
        }

        @Override
        public int drawOrder() {
            return delegate.drawOrder();
        }

        @Override
        public int renderOrder() {
            return delegate.renderOrder();
        }

        @Override
        public float getOpacity() {
            return delegate.getOpacity();
        }

        @Override
        public dev.turboism.sdk.cubism.model.IntSequence masks() {
            return delegate.masks();
        }

        @Override
        public dev.turboism.sdk.cubism.model.FloatSequence vertexPositions() {
            return delegate.vertexPositions();
        }

        @Override
        public dev.turboism.sdk.cubism.model.FloatSequence vertexUvs() {
            return delegate.vertexUvs();
        }

        @Override
        public dev.turboism.sdk.cubism.model.IntSequence indices() {
            return delegate.indices();
        }

        @Override
        public dev.turboism.sdk.cubism.model.Color multiplyColor() {
            return delegate.multiplyColor();
        }

        @Override
        public dev.turboism.sdk.cubism.model.Color screenColor() {
            return delegate.screenColor();
        }

        @Override
        public int parentPartIndex() {
            return delegate.parentPartIndex();
        }

        @Override
        public int parentDeformerIndex() {
            return delegate.parentDeformerIndex();
        }

        @Override
        public dev.turboism.sdk.cubism.model.IntSequence parameters() {
            return delegate.parameters();
        }

        @Override
        public List<dev.turboism.sdk.cubism.id.ArtMeshId> maskIds() {
            return delegate.maskIds();
        }

        @Override
        public boolean invertedMask() {
            return delegate.invertedMask();
        }
    }
}
