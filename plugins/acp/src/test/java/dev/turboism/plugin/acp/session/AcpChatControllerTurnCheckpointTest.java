package dev.turboism.plugin.acp.session;

import static dev.turboism.plugin.acp.session.AcpChatControllerTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.TurboismAcpPlugin;
import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AcpChatControllerTurnCheckpointTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void multiStepTurnCapturesCheckpointAndSupportsBatchedRollbackAndRedo() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        history.record("Initial Setup");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final CapturingTransport transport = new CapturingTransport();
        final AtomicInteger uiMoves = new AtomicInteger();

        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, uiMoves)) {
            attachSession(controller, client, "sess-1");

            // Turn 1: 5 model writes
            controller.sendPrompt("Adjust parameters and deformers");
            final Map<String, Object> promptReq = transport.requestAt(0);
            view.awaitPrompting();
            history.record("Set ParamAngleX");
            history.record("Set ParamAngleY");
            history.record("Move Head Deformer");
            history.record("Set ParamEyeLOpen");
            history.record("Bind ArtMesh");
            sendPromptResult(transport, promptReq.get("id"), "end_turn");
            awaitCondition(() -> !view.shownCheckpoints.isEmpty());

            final TurnCheckpointState captured = view.shownCheckpoints.get(0);
            assertEquals(5, captured.stepCount());
            assertEquals(TurnCheckpointState.Status.READY, captured.status());
            assertEquals("Set ParamAngleX, Set ParamAngleY, Move Head Deformer…", captured.labelsSummary());
            assertEquals(6, history.position());

            // Rollback in batches on UI thread
            controller.invokeTurnCheckpoint(captured.id());
            awaitCondition(() -> history.position() == 1
                    && view.latestState(captured.id()).status() == TurnCheckpointState.Status.ROLLED_BACK);
            awaitSerial(controller);
            flushUi();
            assertTrue(history.moveCalls.size() >= 2, "5-step rollback should be batched: " + history.moveCalls);
            assertTrue(uiMoves.get() >= 2, "moveTo batches must execute through UiScheduler");
            assertTrue(view.feedback.contains("checkpoint.status.rolled-back:false"), view.feedback.toString());

            // Redo back to position 6
            controller.invokeTurnCheckpoint(captured.id());
            awaitCondition(() -> history.position() == 6
                    && view.latestState(captured.id()).status() == TurnCheckpointState.Status.READY);
            awaitSerial(controller);
            flushUi();
            assertTrue(view.feedback.contains("checkpoint.status.redone:false"), view.feedback.toString());

            // Turn 2: pure Q&A (zero model writes) -> no extra checkpoint
            controller.sendPrompt("What is the current parameter range?");
            final Map<String, Object> qaReq = transport.requestAt(1);
            view.awaitPrompting();
            sendPromptResult(transport, qaReq.get("id"), "end_turn");
            awaitCondition(() -> view.failures.contains("status.prompt-empty-response"));
            awaitSerial(controller);
            flushUi();
            assertEquals(1, view.shownCheckpoints.size(), "zero-write Q&A turn must not emit a checkpoint");
        }
    }

    @Test
    void cancelledAndFailedTurnsWithPartialWritesStillCaptureRollbackableCheckpoints() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final CapturingTransport transport = new CapturingTransport();

        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, new AtomicInteger())) {
            attachSession(controller, client, "sess-1");

            // Cancelled turn with 2 partial writes
            controller.sendPrompt("Batch edit 1");
            final Map<String, Object> cancelReq = transport.requestAt(0);
            view.awaitPrompting();
            history.record("Partial Write 1");
            history.record("Partial Write 2");
            sendPromptResult(transport, cancelReq.get("id"), "cancelled");
            awaitCondition(() -> view.shownCheckpoints.size() == 1);

            final TurnCheckpointState cancelled = view.shownCheckpoints.get(0);
            assertEquals(2, cancelled.stepCount());
            assertEquals(TurnCheckpointState.Status.READY, cancelled.status());

            // Roll back partial cancelled writes
            controller.invokeTurnCheckpoint(cancelled.id());
            awaitCondition(() -> history.position() == 0);

            // Failed turn with 1 partial write
            controller.sendPrompt("Batch edit 2");
            final Map<String, Object> failReq = transport.requestAt(1);
            history.record("Partial Before Error");
            sendPromptError(transport, failReq.get("id"), "tool failed midway");
            awaitCondition(() -> view.shownCheckpoints.size() == 2);

            final TurnCheckpointState failed = view.shownCheckpoints.get(1);
            assertEquals(1, failed.stepCount());
            assertEquals("Partial Before Error", failed.labelsSummary());
            controller.invokeTurnCheckpoint(failed.id());
            awaitCondition(() -> history.position() == 0);
        }
    }

    @Test
    void subsequentManualEditsRequireConfirmationAndDocumentSwitchInvalidatesCheckpoint() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final CapturingTransport transport = new CapturingTransport();

        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, new AtomicInteger())) {
            attachSession(controller, client, "sess-1");

            controller.sendPrompt("Edit eyes");
            final Map<String, Object> req = transport.requestAt(0);
            history.record("AI Edit 1");
            history.record("AI Edit 2");
            sendPromptResult(transport, req.get("id"), "end_turn");
            awaitCondition(() -> view.shownCheckpoints.size() == 1);
            final String checkpointId = view.shownCheckpoints.get(0).id();

            // User makes 2 manual edits; host event refreshes controller state
            history.record("Manual Tweak 1");
            history.record("Manual Tweak 2");
            controller.refreshTurnCheckpoints();
            awaitCondition(
                    () -> view.latestState(checkpointId).status() == TurnCheckpointState.Status.SUBSEQUENT_EDITS);
            assertEquals(2, view.latestState(checkpointId).subsequentSteps());

            // Decline confirmation -> cursor unchanged
            view.confirmRollback = false;
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> view.confirmRequests.size() == 1);
            awaitSerial(controller);
            assertEquals(4, history.position());

            // Approve confirmation -> rolls back all 4 steps to position 0
            view.confirmRollback = true;
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> history.position() == 0
                    && view.latestState(checkpointId).status() == TurnCheckpointState.Status.ROLLED_BACK);

            // Switch active document -> invalidated
            history.switchDocument("doc-2", "mgr-2");
            controller.refreshTurnCheckpoints();
            awaitCondition(() -> view.latestState(checkpointId).status() == TurnCheckpointState.Status.INVALIDATED);
            assertEquals(
                    TurnCheckpointState.InvalidationReason.DOCUMENT_CHANGED,
                    view.latestState(checkpointId).invalidationReason());

            // Attempting to invoke invalidated checkpoint reports document-changed error
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> view.feedback.contains("checkpoint.error.document-changed:true"));
        }
    }

    @Test
    void handlesRejectedStalePartialMoveUnavailableAndPromptingGuard() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final CapturingTransport transport = new CapturingTransport();

        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, new AtomicInteger())) {
            attachSession(controller, client, "sess-1");

            controller.sendPrompt("Edit model");
            final Map<String, Object> req = transport.requestAt(0);
            history.record("Step 1");
            history.record("Step 2");
            sendPromptResult(transport, req.get("id"), "end_turn");
            awaitCondition(() -> view.shownCheckpoints.size() == 1);
            final String checkpointId = view.shownCheckpoints.get(0).id();

            // REJECTED_STALE
            history.forcedOutcome.set(HistoryMoveResult.Outcome.REJECTED_STALE);
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> view.feedback.contains("checkpoint.error.stale:true"));

            // PARTIAL_MOVE
            history.forcedOutcome.set(HistoryMoveResult.Outcome.PARTIAL_MOVE);
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> view.feedback.contains("checkpoint.error.partial-move:true"));

            // UNAVAILABLE
            history.forcedOutcome.set(HistoryMoveResult.Outcome.UNAVAILABLE);
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> view.feedback.contains("checkpoint.error.unavailable:true"));

            // Guarded while prompting == true
            history.forcedOutcome.set(null);
            final int movesBefore = history.moveCalls.size();
            controller.sendPrompt("In flight");
            transport.requestAt(1);
            view.awaitPrompting();
            controller.invokeTurnCheckpoint(checkpointId);
            awaitSerial(controller);
            assertEquals(movesBefore, history.moveCalls.size(), "rollback must be ignored while prompting");
        }
    }

    @Test
    void pluginSubscriptionsAreEventDrivenAndNoPollingTimersExistInCheckpointCode() throws Exception {
        assertTrue(TurboismAcpPlugin.class
                .getDeclaredMethod("onHistoryLifecycle", HistoryLifecycleEvent.After.class)
                .isAnnotationPresent(dev.turboism.sdk.event.SubscribeEvent.class));
        assertTrue(TurboismAcpPlugin.class
                .getDeclaredMethod("onProjectDocumentLifecycle", ProjectDocumentLifecycleEvent.class)
                .isAnnotationPresent(dev.turboism.sdk.event.SubscribeEvent.class));

        final Path acpSrc = Path.of("src/main/java/dev/turboism/plugin/acp");
        for (String name : List.of(
                "session/TurnCheckpoint.java",
                "session/TurnCheckpointState.java",
                "TurboismAcpPlugin.java",
                "session/AcpChatController.java")) {
            final String source = Files.readString(acpSrc.resolve(name), StandardCharsets.UTF_8);
            assertFalse(source.contains("javax.swing.Timer"), name + " must not use javax.swing.Timer");
            assertFalse(source.contains("java.util.Timer"), name + " must not use java.util.Timer");
            assertFalse(
                    source.contains("ScheduledExecutorService"),
                    name + " must not use ScheduledExecutorService polling");
        }
    }

    @Test
    void sessionSwitchClearsActiveCheckpointsUnconditionally() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        history.record("Base");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final AtomicInteger uiMoves = new AtomicInteger();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, uiMoves)) {
            attachSession(controller, client, "sess-1");

            controller.sendPrompt("Apply change");
            final Map<String, Object> promptRequest = transport.requestAt(0);
            history.record("AI Change");
            sendPromptResult(transport, promptRequest.get("id"), "end_turn");
            awaitCondition(() -> view.shownCheckpoints.size() == 1);
            assertEquals(1, controller.activeCheckpointCountForTest());

            // Switching sessions (selectSession -> loadSession -> completeLoadTransaction) clears active checkpoints.
            controller.selectSession("sess-2");
            final Map<String, Object> loadRequest = transport.requestAt(1);
            final Map<String, Object> loadResponse =
                    Map.of("jsonrpc", "2.0", "id", loadRequest.get("id"), "result", Map.of());
            transport.serverStdout.write(
                    (dev.turboism.sdk.json.Json.stringify(loadResponse) + "\n").getBytes(StandardCharsets.UTF_8));
            transport.serverStdout.flush();
            awaitSerial(controller);
            assertEquals(0, controller.activeCheckpointCountForTest());
        }
    }

    @Test
    void activeCheckpointsAreBoundedAndEvictPermanentlyInvalidatedEntries() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        history.record("Base");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final AtomicInteger uiMoves = new AtomicInteger();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, uiMoves)) {
            attachSession(controller, client, "sess-bound");

            final int totalTurns = AcpChatController.MAX_ACTIVE_CHECKPOINTS + 3;
            for (int turn = 0; turn < totalTurns; turn++) {
                final int expectedCount = turn + 1;
                controller.sendPrompt("Turn " + turn);
                final Map<String, Object> promptRequest = transport.requestAt(turn);
                history.record("Edit " + turn);
                sendPromptResult(transport, promptRequest.get("id"), "end_turn");
                awaitCondition(() -> view.shownCheckpoints.size() == expectedCount);
            }
            assertEquals(AcpChatController.MAX_ACTIVE_CHECKPOINTS, controller.activeCheckpointCountForTest());
            final String evictedId = view.shownCheckpoints.get(0).id();
            assertEquals(
                    TurnCheckpointState.Status.INVALIDATED,
                    view.latestState(evictedId).status());

            // Same doc binding with bumped generation -> HISTORY_CHANGED (terminal) evicts all entries on refresh.
            history.bumpGenerationOnly();
            controller.refreshTurnCheckpoints();
            awaitSerial(controller);
            assertEquals(0, controller.activeCheckpointCountForTest());
        }
    }

    @Test
    void confirmationDoesNotBlockSerialExecutorWhilePending() throws Exception {
        final FakeCubismHistory history = new FakeCubismHistory("doc-1", "mgr-1");
        history.record("Base");
        final CheckpointRecordingView view = new CheckpointRecordingView();
        final AtomicReference<java.util.function.Consumer<Boolean>> pendingConfirmation = new AtomicReference<>();
        view.asyncConfirmHandler = pendingConfirmation::set;
        final AtomicInteger uiMoves = new AtomicInteger();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = controller(history, view, uiMoves)) {
            attachSession(controller, client, "sess-async");

            controller.sendPrompt("AI edit");
            final Map<String, Object> promptRequest = transport.requestAt(0);
            history.record("AI Step");
            sendPromptResult(transport, promptRequest.get("id"), "end_turn");
            awaitCondition(() -> view.shownCheckpoints.size() == 1);
            final String checkpointId = view.shownCheckpoints.get(0).id();

            // Add manual edit so rollback requires confirmation.
            history.record("Manual Step");
            controller.refreshTurnCheckpoints();
            awaitCondition(
                    () -> view.latestState(checkpointId).status() == TurnCheckpointState.Status.SUBSEQUENT_EDITS);

            // Invoke rollback; confirmation is held open asynchronously.
            controller.invokeTurnCheckpoint(checkpointId);
            awaitCondition(() -> pendingConfirmation.get() != null);

            // Verify serial executor is NOT blocked while confirmation dialog is open.
            awaitSerial(controller);

            // Approve confirmation asynchronously and verify rollback completes.
            pendingConfirmation.get().accept(true);
            awaitCondition(() -> history.position() == 1
                    && view.latestState(checkpointId).status() == TurnCheckpointState.Status.ROLLED_BACK);
        }
    }

    private AcpChatController controller(
            final FakeCubismHistory history, final CheckpointRecordingView view, final AtomicInteger uiMoves) {
        final MemoryConfig config = new MemoryConfig();
        final CapturingLogger logger = new CapturingLogger();
        final CubismFacade cubism = (CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "history" -> history;
                    case "model" -> dev.turboism.sdk.cubism.model.CubismModelAccess.unavailable();
                    case "isHostPresent" -> true;
                    case "toString" -> "FakeCubismFacade";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> null;
                });
        final UiScheduler scheduler = new UiScheduler() {
            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable task) {
                uiMoves.incrementAndGet();
                task.run();
                return () -> {};
            }

            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
                uiMoves.incrementAndGet();
                task.run();
                return () -> {};
            }
        };
        final PluginContext context = FakePluginContext.builder()
                .config(config)
                .logger(logger)
                .paths(FakePluginPaths.of(
                        temporaryDirectory.resolve("data/dev.turboism.plugin.acp"),
                        temporaryDirectory.resolve("state/dev.turboism.plugin.acp"),
                        temporaryDirectory.resolve("cache/dev.turboism.plugin.acp")))
                .cubism(cubism)
                .uiScheduler(scheduler)
                .build();
        final AcpPluginSettings settings = new AcpPluginSettings(config, logger);
        return new AcpChatController(context, settings, view);
    }

    private static void attachSession(
            final AcpChatController controller, final AcpClient client, final String sessionId) throws Exception {
        final java.lang.reflect.Field clientField = AcpChatController.class.getDeclaredField("client");
        clientField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final AtomicReference<AcpClient> ref = (AtomicReference<AcpClient>) clientField.get(controller);
        ref.set(client);

        final java.lang.reflect.Field sessionField = AcpChatController.class.getDeclaredField("session");
        sessionField.setAccessible(true);
        sessionField.set(
                controller,
                new AcpSession(
                        sessionId,
                        List.of(),
                        new AcpClient.AcpCapabilities(true, true, false, false, false, false, false)));
    }

    private static void sendPromptResult(final CapturingTransport transport, final Object id, final String stopReason)
            throws Exception {
        final Map<String, Object> response =
                Map.of("jsonrpc", "2.0", "id", id, "result", Map.of("stopReason", stopReason));
        transport.serverStdout.write(
                (dev.turboism.sdk.json.Json.stringify(response) + "\n").getBytes(StandardCharsets.UTF_8));
        transport.serverStdout.flush();
    }

    private static void sendPromptError(final CapturingTransport transport, final Object id, final String message)
            throws Exception {
        final Map<String, Object> response =
                Map.of("jsonrpc", "2.0", "id", id, "error", Map.of("code", -32000L, "message", message));
        transport.serverStdout.write(
                (dev.turboism.sdk.json.Json.stringify(response) + "\n").getBytes(StandardCharsets.UTF_8));
        transport.serverStdout.flush();
    }

    private static void awaitSerial(final AcpChatController controller) throws Exception {
        final java.lang.reflect.Field serialField = AcpChatController.class.getDeclaredField("serial");
        serialField.setAccessible(true);
        final java.util.concurrent.ExecutorService serial =
                (java.util.concurrent.ExecutorService) serialField.get(controller);
        final CountDownLatch done = new CountDownLatch(1);
        serial.execute(done::countDown);
        assertTrue(done.await(5, TimeUnit.SECONDS), "serial executor timed out");
    }

    private static void flushUi() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void awaitCondition(final CheckedCondition condition) throws Exception {
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            flushUi();
            if (condition.test()) return;
            Thread.sleep(5L);
        }
        flushUi();
        assertTrue(condition.test(), "timed out waiting for checkpoint condition");
    }

    private static final class CheckpointRecordingView extends RecordingView {
        final List<TurnCheckpointState> shownCheckpoints = new CopyOnWriteArrayList<>();
        final Map<String, TurnCheckpointState> latestById = new java.util.concurrent.ConcurrentHashMap<>();
        final List<String> feedback = new CopyOnWriteArrayList<>();
        final List<TurnCheckpointState> confirmRequests = new CopyOnWriteArrayList<>();
        volatile boolean confirmRollback = true;
        volatile java.util.function.Consumer<java.util.function.Consumer<Boolean>> asyncConfirmHandler;

        @Override
        public void confirmCheckpointRollbackAsync(
                final TurnCheckpointState checkpoint, final java.util.function.Consumer<Boolean> onResult) {
            confirmRequests.add(checkpoint);
            final var handler = asyncConfirmHandler;
            if (handler != null) {
                handler.accept(onResult);
                return;
            }
            onResult.accept(confirmRollback);
        }

        @Override
        public void showTurnCheckpoint(final TurnCheckpointState checkpoint) {
            shownCheckpoints.add(checkpoint);
            latestById.put(checkpoint.id(), checkpoint);
        }

        @Override
        public void updateTurnCheckpoints(final List<TurnCheckpointState> checkpoints) {
            for (TurnCheckpointState state : checkpoints) {
                latestById.put(state.id(), state);
            }
        }

        @Override
        public void showCheckpointFeedback(final String localizationKey, final boolean error) {
            feedback.add(localizationKey + ":" + error);
        }

        @Override
        public boolean confirmCheckpointRollback(final TurnCheckpointState checkpoint) {
            confirmRequests.add(checkpoint);
            return confirmRollback;
        }

        TurnCheckpointState latestState(final String id) {
            final TurnCheckpointState state = latestById.get(id);
            assertNotNull(state, "missing checkpoint state for " + id);
            return state;
        }
    }

    private static final class FakeCubismHistory implements CubismHistory {
        private final List<HistoryEntry> entries = new ArrayList<>();
        private final List<Integer> moveCalls = new CopyOnWriteArrayList<>();
        private final AtomicReference<HistoryMoveResult.Outcome> forcedOutcome = new AtomicReference<>();
        private final AtomicBoolean unavailable = new AtomicBoolean();
        private String docId;
        private String mgrId;
        private long generation = 1L;
        private long revision = 1L;
        private int position;
        private int nextEntrySeq = 1;

        FakeCubismHistory(final String docId, final String mgrId) {
            this.docId = docId;
            this.mgrId = mgrId;
        }

        synchronized void record(final String label) {
            while (entries.size() > position) {
                entries.remove(entries.size() - 1);
            }
            entries.add(new HistoryEntry(
                    entries.size(),
                    label,
                    true,
                    Optional.empty(),
                    Optional.of(new HistoryEntryId("entry-" + nextEntrySeq++)),
                    Optional.empty()));
            position = entries.size();
            revision++;
        }

        synchronized void switchDocument(final String newDocId, final String newMgrId) {
            docId = newDocId;
            mgrId = newMgrId;
            entries.clear();
            position = 0;
            generation++;
            revision = 1L;
        }

        synchronized void bumpGenerationOnly() {
            docId = "doc-1";
            mgrId = "mgr-1";
            entries.clear();
            position = 0;
            generation++;
            revision = 1L;
        }

        synchronized int position() {
            return position;
        }

        @Override
        public synchronized HistorySnapshot snapshot() {
            if (unavailable.get()) {
                return HistorySnapshot.unavailable();
            }
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    generation,
                    revision,
                    position,
                    List.copyOf(entries),
                    position > 0,
                    position < entries.size(),
                    docId,
                    mgrId);
        }

        @Override
        public synchronized HistoryMoveResult moveTo(
                final long expectedGeneration, final long expectedRevision, final int target) {
            moveCalls.add(target);
            final HistoryMoveResult.Outcome forced = forcedOutcome.get();
            if (forced != null) {
                return new HistoryMoveResult(forced, snapshot(), Optional.of("forced." + forced.name()));
            }
            if (unavailable.get()) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.UNAVAILABLE,
                        HistorySnapshot.unavailable(),
                        Optional.of("unavailable"));
            }
            if (expectedGeneration != generation || expectedRevision != revision) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.REJECTED_STALE, snapshot(), Optional.of("stale"));
            }
            if (target < 0 || target > entries.size()) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.INVALID_POSITION, snapshot(), Optional.of("invalid"));
            }
            position = target;
            revision++;
            return new HistoryMoveResult(HistoryMoveResult.Outcome.MOVED, snapshot(), Optional.empty());
        }

        @Override
        public synchronized boolean isCurrentBinding(final HistorySnapshot snapshot) {
            return !unavailable.get()
                    && snapshot != null
                    && snapshot.availability() == HistorySnapshot.Availability.AVAILABLE
                    && docId.equals(snapshot.documentBindingId())
                    && mgrId.equals(snapshot.managerBindingId());
        }
    }
}
