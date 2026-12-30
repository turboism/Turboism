package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpPermissionFormatter;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpThoughtStreamSplitter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import javax.swing.SwingUtilities;

/** Owns ACP stream event dispatch, session-load replay transactions, and bounded EDT coalescing. */
final class AcpStreamDispatch {

    private static final int MAX_PENDING_UI_UPDATES = 256;

    private final AcpChatController controller;
    private final AcpThoughtStreamSplitter thoughtSplitter = new AcpThoughtStreamSplitter();

    AcpStreamDispatch(final AcpChatController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    void agentText(final AcpClient source, final String sessionId, final String text) {
        thoughtSplitter.accept(
                text,
                reply -> sourceEvent(source, sessionId, new AgentTextEvent(reply)),
                thought -> sourceEvent(source, sessionId, new AgentThoughtEvent(thought)));
    }

    void flushThoughtSplitter(final AcpClient source, final String sessionId) {
        thoughtSplitter.flush(
                reply -> sourceEvent(source, sessionId, new AgentTextEvent(reply)),
                thought -> sourceEvent(source, sessionId, new AgentThoughtEvent(thought)));
    }

    void resetThoughtSplitter() {
        thoughtSplitter.reset();
    }

    LoadTransaction beginLoadTransaction(final AcpClient source, final String sessionId) {
        thoughtSplitter.reset();
        synchronized (controller.stateLock) {
            controller.loadTransaction =
                    new LoadTransaction(controller, source, sessionId, controller.generationCounter);
            return controller.loadTransaction;
        }
    }

    // LoadTransaction reference identity guards against completing a superseded load.
    @SuppressWarnings("ReferenceEquality")
    boolean completeLoadTransaction(final LoadTransaction load, final AcpSession restored, final Runnable onComplete) {
        final List<ReplayEvent> replay;
        final AcpSession previous;
        final AcpSession enriched;
        final long generation;
        synchronized (controller.stateLock) {
            if (!currentLoadTransactionLocked(load)) return false;
            controller.loadTransaction = null;
            previous = controller.session;
            enriched = restored.withConfigOptions(controller.enrichedConfigOptions(restored.configOptions()));
            controller.session = enriched;
            controller.sessionGeneration = controller.generationCounter;
            generation = controller.generationCounter;
            controller.activeConfigUpdate = null;
            replay = load.events();
        }
        controller.sessionApprovedTools.clear();
        controller.checkpoints.clearActiveCheckpoints();
        final var saved = controller.historyCoordinator.bindHistory(restored, true, replay);
        final String label = controller.history == null ? null : controller.history.agent();
        if (!enqueueUi(
                () -> {
                    if (label != null) controller.view.clearTranscript();
                    onComplete.run();
                    if (activeGeneration(load.source(), load.sessionId(), generation)) {
                        controller.view.showCommandDescriptors(
                                mergeBuiltinCommands(load.source().commandDescriptors(load.sessionId())),
                                load.source().nativeCodex());
                    }
                    if (label != null) controller.view.showHistory(saved, label);
                    for (ReplayEvent event : replay) {
                        if (label != null && !(event instanceof PlanEvent || event instanceof UsageEvent)) continue;
                        if (activeGeneration(load.source(), load.sessionId(), generation)) {
                            event.deliver(controller.view);
                        }
                    }
                    if (label == null
                            && previous != null
                            && !previous.sessionId().equals(restored.sessionId())
                            && activeGeneration(load.source(), load.sessionId(), generation)) {
                        controller.view.animateSessionSwitch();
                    }
                },
                false)) {
            synchronized (controller.stateLock) {
                if (controller.session == enriched) controller.session = previous;
            }
            return false;
        }
        controller.initialPromptPending = false;
        controller.promptedTargetSdk = controller.targetSdk();
        if (controller.history == null && restored.durableSessionsAvailable()) {
            controller.sessionOperations.rememberSession(restored.sessionId(), "");
        }
        controller.sessionOperations.saveSessionIdSafely(
                restored.durableSessionsAvailable() ? restored.sessionId() : null);
        return true;
    }

    private boolean currentLoadTransactionLocked(final LoadTransaction load) {
        return controller.loadTransaction == load
                && controller.client.get() == load.source()
                && !controller.closed.get()
                && controller.generationCounter == load.generation();
    }

    void discardLoadTransaction(final LoadTransaction load) {
        synchronized (controller.stateLock) {
            if (controller.loadTransaction == load) controller.loadTransaction = null;
        }
    }

    boolean discardCurrentLoadTransaction(final LoadTransaction load) {
        synchronized (controller.stateLock) {
            if (!currentLoadTransactionLocked(load)) return false;
            controller.loadTransaction = null;
            return true;
        }
    }

    boolean loadGenerationCurrent(final LoadTransaction load) {
        synchronized (controller.stateLock) {
            return !controller.closed.get()
                    && controller.client.get() == load.source()
                    && controller.generationCounter == load.generation();
        }
    }

    void discardLoadTransaction(final AcpClient source) {
        synchronized (controller.stateLock) {
            if (controller.loadTransaction != null && controller.loadTransaction.source() == source) {
                controller.loadTransaction = null;
            }
        }
    }

    void discardLoadTransaction() {
        synchronized (controller.stateLock) {
            controller.loadTransaction = null;
        }
    }

    void configOptions(final AcpClient source, final String sessionId, final List<AcpConfigOption> options) {
        synchronized (controller.stateLock) {
            final AcpSession current = controller.session;
            if (controller.client.get() != source
                    || current == null
                    || !current.sessionId().equals(sessionId)
                    || controller.loadTransaction != null) {
                return;
            }
            controller.session = current.withConfigOptions(controller.enrichedConfigOptions(options));
        }
        ui(() -> controller.view.showConfigOptions(controller.enrichedConfigOptions(options)));
    }

    void publishCommands(final AcpClient source, final String sessionId) {
        if (source == null || !activeSession(source, sessionId)) return;
        ui(() -> {
            if (activeSession(source, sessionId)) {
                controller.view.showCommandDescriptors(
                        mergeBuiltinCommands(source.commandDescriptors(sessionId)), source.nativeCodex());
            }
        });
    }

    private static List<dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor> mergeBuiltinCommands(
            final List<dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor> agentCommands) {
        final var merged = new java.util.ArrayList<
                dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor>(agentCommands.size() + 1);
        merged.add(AcpSessionOperations.ONE_OFF_COMMAND_DESCRIPTOR);
        merged.addAll(agentCommands);
        return dev.turboism.plugin.acp.support.AcpSlashCommandSupport.normalizeDescriptors(merged);
    }

    void terminated(final AcpClient source) {
        discardLoadTransaction(source);
        controller.submit(() -> {
            if (!controller.client.compareAndSet(source, null)) return;
            controller.historyCoordinator.finishRecording(false);
            discardLoadTransaction(source);
            controller.sessionApprovedTools.clear();
            synchronized (controller.stateLock) {
                controller.session = null;
                controller.ephemeralSessionId = null;
                controller.activeConfigUpdate = null;
            }
            controller.mcpConnection = null;
            controller.prompting = false;
            ui(() -> controller.view.showFailure("status.process-terminated"));
        });
    }

    AcpListener.PermissionDecision permission(
            final AcpClient source, final String sessionId, final AcpListener.PermissionRequest request) {
        final long generation;
        synchronized (controller.stateLock) {
            if (controller.loadTransaction != null || !activeSession(source, sessionId)) {
                return AcpListener.PermissionDecision.CANCELLED;
            }
            generation = controller.sessionGeneration;
        }
        if (controller.permissionMode == AcpChatController.PermissionMode.AUTO) {
            return activeGeneration(source, sessionId, generation)
                    ? AcpListener.PermissionDecision.ALLOW_ALWAYS
                    : AcpListener.PermissionDecision.CANCELLED;
        }
        final String approvalKey = AcpPermissionFormatter.approvalKey(request);
        if (controller.sessionApprovedTools.contains(approvalKey)) {
            return activeGeneration(source, sessionId, generation)
                    ? AcpListener.PermissionDecision.ALLOW_ALWAYS
                    : AcpListener.PermissionDecision.CANCELLED;
        }
        ui(() -> controller.view.onPermissionWaitChanged(true));
        final AcpListener.PermissionDecision decision;
        try {
            decision = controller.view.requestPermission(request);
        } finally {
            ui(() -> controller.view.onPermissionWaitChanged(false));
        }
        if (!activeGeneration(source, sessionId, generation)) {
            return AcpListener.PermissionDecision.CANCELLED;
        }
        if (decision == AcpListener.PermissionDecision.ALLOW_ALWAYS) {
            controller.sessionApprovedTools.add(approvalKey);
        }
        return decision;
    }

    AcpQuestion.Response question(final AcpClient source, final String sessionId, final AcpQuestion.Request request) {
        final long generation;
        synchronized (controller.stateLock) {
            if (controller.loadTransaction != null || !activeSession(source, sessionId)) {
                return AcpQuestion.Response.CANCELLED;
            }
            generation = controller.sessionGeneration;
        }
        ui(() -> controller.view.onPermissionWaitChanged(true));
        final AcpQuestion.Response response;
        try {
            response = controller.view.requestQuestion(request);
        } finally {
            ui(() -> controller.view.onPermissionWaitChanged(false));
        }
        if (!activeGeneration(source, sessionId, generation) || response == null) {
            return AcpQuestion.Response.CANCELLED;
        }
        return response;
    }

    void sourceEvent(final AcpClient source, final String sessionId, final ReplayEvent event) {
        final long generation;
        synchronized (controller.stateLock) {
            if (controller.loadTransaction != null) {
                controller.loadTransaction.add(source, sessionId, event);
                return;
            }
            if (!activeSession(source, sessionId)) return;
            if (controller.recording != null && !(event instanceof UserTextEvent || event instanceof UserImageEvent)) {
                controller.recording.accept(event);
            }
            if (hasOutput(event)) controller.receivedOutput.incrementAndGet();
            generation = controller.sessionGeneration;
            enqueueStreamEvent(source, sessionId, generation, event);
        }
    }

    static boolean hasOutput(final ReplayEvent event) {
        if (event instanceof AgentTextEvent text) return !text.text().isBlank();
        if (event instanceof AgentThoughtEvent thought) return !thought.text().isBlank();
        if (event instanceof PlanEvent || event instanceof UsageEvent) return false;
        return true;
    }

    private Runnable guardedDelivery(
            final AcpClient source, final String sessionId, final long generation, final ReplayEvent event) {
        return () -> {
            if (!activeGeneration(source, sessionId, generation)) return;
            event.deliver(controller.view);
        };
    }

    boolean activeSession(final AcpClient source, final String sessionId) {
        final AcpSession current = controller.session;
        final String ephemeral = controller.ephemeralSessionId;
        return controller.client.get() == source
                && ((current != null && current.sessionId().equals(sessionId))
                        || (ephemeral != null && ephemeral.equals(sessionId)));
    }

    boolean activeGeneration(final AcpClient source, final String sessionId, final long generation) {
        synchronized (controller.stateLock) {
            final boolean matchesSession = (controller.session != null
                            && controller.session.sessionId().equals(sessionId))
                    || (controller.ephemeralSessionId != null && controller.ephemeralSessionId.equals(sessionId));
            return !controller.closed.get()
                    && controller.client.get() == source
                    && matchesSession
                    && controller.sessionGeneration == generation;
        }
    }

    boolean ui(final Runnable work) {
        return enqueueUi(work, false, null);
    }

    private void enqueueStreamEvent(
            final AcpClient source, final String sessionId, final long generation, final ReplayEvent event) {
        final StreamCoalesceKey stream = new StreamCoalesceKey(source, sessionId, generation, event);
        enqueueUi(guardedDelivery(source, sessionId, generation, event), true, stream);
    }

    boolean enqueueUi(final Runnable work, final boolean droppable) {
        return enqueueUi(work, droppable, null);
    }

    private boolean enqueueUi(final Runnable work, final boolean droppable, final StreamCoalesceKey stream) {
        if (controller.closed.get()) return false;
        if (SwingUtilities.isEventDispatchThread()) {
            work.run();
            return true;
        }
        boolean schedule = false;
        synchronized (controller.uiLock) {
            if (controller.closed.get()) return false;
            if (controller.pendingUi.size() >= MAX_PENDING_UI_UPDATES) {
                final UiUpdate dropped = controller.pendingUi.stream()
                        .filter(UiUpdate::droppable)
                        .findFirst()
                        .orElse(null);
                if (dropped == null) {
                    if (droppable) reportUiOverflow();
                    return false;
                }
                controller.pendingUi.remove(dropped);
                reportUiOverflow();
            }
            controller.pendingUi.addLast(new UiUpdate(work, droppable, stream));
            if (!controller.uiDrainScheduled) {
                controller.uiDrainScheduled = true;
                schedule = true;
            }
        }
        if (schedule) SwingUtilities.invokeLater(this::drainUi);
        return true;
    }

    private void reportUiOverflow() {
        if (!controller.uiOverflowReported) {
            controller.uiOverflowReported = true;
            controller.context.logger().warn("Turboism ACP dropped excess UI updates");
        }
    }

    /**
     * Drains queued UI tasks on the EDT, coalescing consecutive same-session stream chunks into a
     * single view call so rapid token bursts trigger one Swing layout pass instead of many.
     */
    // Runnable identity checks coalesce and bound queued UI drain tasks.
    @SuppressWarnings("ReferenceEquality")
    private void drainUi() {
        while (true) {
            final Runnable workToRun;
            synchronized (controller.uiLock) {
                if (controller.closed.get()) {
                    controller.pendingUi.clear();
                    controller.uiDrainScheduled = false;
                    return;
                }
                final UiUpdate first = controller.pendingUi.pollFirst();
                if (first == null) {
                    controller.uiDrainScheduled = false;
                    controller.uiOverflowReported = false;
                    return;
                }
                if (first.stream() != null) {
                    StreamCoalesceKey current = first.stream();
                    while (!controller.pendingUi.isEmpty()) {
                        final UiUpdate next = controller.pendingUi.peekFirst();
                        if (next == null || next.stream() == null) break;
                        final ReplayEvent merged = mergeStreamEvents(current, next.stream());
                        if (merged == null) break;
                        controller.pendingUi.pollFirst();
                        current = new StreamCoalesceKey(
                                current.source(), current.sessionId(), current.generation(), merged);
                    }
                    workToRun = current == first.stream()
                            ? first.work()
                            : guardedDelivery(
                                    current.source(), current.sessionId(), current.generation(), current.event());
                } else {
                    workToRun = first.work();
                }
            }
            try {
                workToRun.run();
            } catch (RuntimeException failure) {
                controller.context.logger().warn("Turboism ACP UI update failed safely");
            }
        }
    }

    // StreamCoalesceKey source identity ensures only chunks from the same stream merge.
    @SuppressWarnings("ReferenceEquality")
    private static ReplayEvent mergeStreamEvents(final StreamCoalesceKey prev, final StreamCoalesceKey incoming) {
        if (prev.source() != incoming.source()
                || prev.generation() != incoming.generation()
                || !prev.sessionId().equals(incoming.sessionId())) {
            return null;
        }
        if (prev.event() instanceof AgentTextEvent a && incoming.event() instanceof AgentTextEvent b) {
            return new AgentTextEvent(a.text() + b.text());
        }
        if (prev.event() instanceof AgentThoughtEvent a && incoming.event() instanceof AgentThoughtEvent b) {
            return new AgentThoughtEvent(a.text() + b.text());
        }
        if (prev.event() instanceof PlanEvent && incoming.event() instanceof PlanEvent b) {
            return b;
        }
        if (prev.event() instanceof UsageEvent a && incoming.event() instanceof UsageEvent b) {
            return new UsageEvent(a.outputTokens() + b.outputTokens());
        }
        return null;
    }

    private static long utf8Bytes(final String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    sealed interface ReplayEvent
            permits UserTextEvent,
                    UserImageEvent,
                    ImageEvent,
                    AgentTextEvent,
                    AgentThoughtEvent,
                    ToolCallEvent,
                    ToolCallUpdateEvent,
                    ToolInputEvent,
                    PlanEvent,
                    UsageEvent {
        long textBytes();

        void deliver(AcpChatController.View target);
    }

    record UserTextEvent(String text) implements ReplayEvent {
        UserTextEvent {
            text = Objects.requireNonNull(text, "text");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(text);
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            final String visible = AcpChatController.stripPromptPrefix(text);
            if (!visible.isBlank()) target.appendUser(visible);
        }
    }

    record UserImageEvent(AcpAttachment image) implements ReplayEvent {
        @Override
        public long textBytes() {
            return image.data().length();
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.appendAttachment(image, true);
        }
    }

    record PlanEvent(List<AcpPlanTracker.Item> entries) implements ReplayEvent {
        PlanEvent {
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }

        @Override
        public long textBytes() {
            long sum = 0L;
            for (AcpPlanTracker.Item item : entries) {
                sum += utf8Bytes(item.content()) + utf8Bytes(item.activeLabel()) + 16L;
            }
            return sum;
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.showPlan(entries);
        }
    }

    record UsageEvent(long outputTokens) implements ReplayEvent {
        @Override
        public long textBytes() {
            return 8L;
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.recordUsageTokens(outputTokens);
        }
    }

    record ToolInputEvent(String toolCallId, String input) implements ReplayEvent {
        ToolInputEvent {
            Objects.requireNonNull(toolCallId, "toolCallId");
            Objects.requireNonNull(input, "input");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(toolCallId) + utf8Bytes(input);
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.updateToolInput(toolCallId, input);
        }
    }

    record ImageEvent(AcpAttachment image) implements ReplayEvent {
        @Override
        public long textBytes() {
            return image.data().length();
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.appendAttachment(image, false);
        }
    }

    record AgentTextEvent(String text) implements ReplayEvent {
        AgentTextEvent {
            text = Objects.requireNonNull(text, "text");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(text);
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.appendAgent(text);
        }
    }

    record AgentThoughtEvent(String text) implements ReplayEvent {
        AgentThoughtEvent {
            text = Objects.requireNonNull(text, "text");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(text);
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.appendThinking(text);
        }
    }

    record ToolCallEvent(String toolCallId, String title, String kind, String status) implements ReplayEvent {
        ToolCallEvent {
            toolCallId = Objects.requireNonNull(toolCallId, "toolCallId");
            title = Objects.requireNonNull(title, "title");
            kind = Objects.requireNonNull(kind, "kind");
            status = Objects.requireNonNull(status, "status");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(toolCallId) + utf8Bytes(title) + utf8Bytes(kind) + utf8Bytes(status);
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.appendTool(toolCallId, title, kind, status);
        }
    }

    record ToolCallUpdateEvent(String toolCallId, String status, String content) implements ReplayEvent {
        ToolCallUpdateEvent {
            toolCallId = Objects.requireNonNull(toolCallId, "toolCallId");
            status = Objects.requireNonNull(status, "status");
            content = Objects.requireNonNull(content, "content");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(toolCallId) + utf8Bytes(status) + utf8Bytes(content);
        }

        @Override
        public void deliver(final AcpChatController.View target) {
            target.updateTool(toolCallId, status, content);
        }
    }

    static final class LoadTransaction {
        private final AcpChatController controller;
        private final AcpClient source;
        private final String sessionId;
        private final long generation;
        private final ArrayDeque<ReplayEvent> events = new ArrayDeque<>();
        private long textBytes;
        private boolean overflowReported;

        LoadTransaction(
                final AcpChatController controller,
                final AcpClient source,
                final String sessionId,
                final long generation) {
            this.controller = Objects.requireNonNull(controller, "controller");
            this.source = Objects.requireNonNull(source, "source");
            this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
            this.generation = generation;
        }

        AcpClient source() {
            return source;
        }

        String sessionId() {
            return sessionId;
        }

        long generation() {
            return generation;
        }

        List<ReplayEvent> events() {
            return List.copyOf(events);
        }

        boolean hasTranscript() {
            return events.stream().anyMatch(AcpStreamDispatch::hasOutput);
        }

        void add(final AcpClient eventSource, final String eventSessionId, final ReplayEvent event) {
            if (eventSource != source
                    || !sessionId.equals(eventSessionId)
                    || generation != controller.generationCounter
                    || overflowReported) {
                return;
            }
            if (event instanceof UserTextEvent incoming && events.peekLast() instanceof UserTextEvent previous) {
                final long deltaBytes = utf8Bytes(incoming.text());
                if (deltaBytes > AcpChatController.MAX_PENDING_LOAD_TEXT_BYTES - textBytes) {
                    overflowReported = true;
                    controller.context.logger().warn("Turboism ACP dropped excess session-load replay events");
                    return;
                }
                events.removeLast();
                events.addLast(new UserTextEvent(previous.text() + incoming.text()));
                textBytes += deltaBytes;
                return;
            }
            final long eventBytes = event.textBytes();
            if (events.size() >= AcpChatController.MAX_PENDING_LOAD_EVENTS
                    || eventBytes > AcpChatController.MAX_PENDING_LOAD_TEXT_BYTES - textBytes) {
                overflowReported = true;
                controller.context.logger().warn("Turboism ACP dropped excess session-load replay events");
                return;
            }
            events.addLast(event);
            textBytes += eventBytes;
        }
    }

    record StreamCoalesceKey(AcpClient source, String sessionId, long generation, ReplayEvent event) {}

    record UiUpdate(Runnable work, boolean droppable, StreamCoalesceKey stream) {
        UiUpdate {
            work = Objects.requireNonNull(work, "work");
        }
    }
}
