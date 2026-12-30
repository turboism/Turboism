package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpPermissionCancellation;
import dev.turboism.plugin.acp.support.AcpQuestion;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates incoming interactive ACP requests ({@code session/request_permission} and
 * {@code session/request_question}), per-session cancellation scopes, and the bounded worker thread
 * that collects user decisions without blocking the stdout reader.
 */
final class AcpInteractiveRequestRouter {

    interface Host {
        AcpClient client();

        AcpListener listener();

        boolean isClosed();

        void sendResult(Object id, Object result);

        void sendError(Object id, long code, String message);

        void fail(AcpException failure);
    }

    private final Host host;
    private final int maxPendingScopes;
    private final ConcurrentHashMap<String, AcpPermissionCancellation> permissionScopes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Object, Object> permissionRequests = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor permissionExecutor = new ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(8),
            runnable -> {
                final Thread thread = new Thread(runnable, "turboism-acp-permission");
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());

    AcpInteractiveRequestRouter(final Host host, final int maxPendingScopes) {
        this.host = Objects.requireNonNull(host, "host");
        this.maxPendingScopes = maxPendingScopes;
    }

    void handleIncomingRequest(final Object id, final String method, final Map<String, Object> params) {
        if (AcpQuestion.REQUEST_METHOD.equals(method)) {
            incomingQuestionRequest(id, params);
            return;
        }
        if (!"session/request_permission".equals(method)) {
            host.sendError(id, -32601L, "Method not found");
            return;
        }
        final String sessionId = AcpPayloadCodec.safeSessionId(params.get("sessionId"));
        if (sessionId == null) {
            host.sendError(id, -32602L, "Invalid session id");
            return;
        }
        final Map<String, Object> toolCall = AcpPayloadCodec.objectOrEmpty(params.get("toolCall"));
        final AcpClient.PermissionOptionSet optionSet = AcpPayloadCodec.permissionOptions(params.get("options"));
        if (optionSet == null) {
            host.sendError(id, -32602L, "Unsupported permission options");
            return;
        }
        final AcpListener.PermissionRequest request = new AcpListener.PermissionRequest(
                AcpPayloadCodec.redactedUi(
                        AcpPayloadCodec.display(toolCall.get("title")), AcpPayloadCodec.MAX_UI_METADATA_CHARS),
                AcpPayloadCodec.redactedUi(
                        AcpPayloadCodec.display(toolCall.get("kind")), AcpPayloadCodec.MAX_UI_METADATA_CHARS),
                AcpPayloadCodec.redactedUi(
                        AcpPayloadCodec.display(toolCall.get("toolCallId")), AcpPayloadCodec.MAX_UI_METADATA_CHARS),
                AcpPayloadCodec.permissionDetails(toolCall.get("rawInput")),
                optionSet);
        if (permissionRequests.size() >= 9) {
            sendCancelledPermission(id);
            return;
        }
        final AcpPermissionCancellation scope = permissionScope(sessionId, false);
        if (scope == null) {
            sendCancelledPermission(id);
            return;
        }
        final PendingPermission pendingPermission = new PendingPermission(id, sessionId, request, scope);
        if (permissionRequests.putIfAbsent(id, pendingPermission) != null) {
            host.fail(new AcpException("duplicate permission request id"));
            return;
        }
        pendingPermission.register();
        if (pendingPermission.answered.get()) return;
        try {
            permissionExecutor.execute(pendingPermission.work);
            if (pendingPermission.answered.get()) permissionExecutor.remove(pendingPermission.work);
        } catch (RejectedExecutionException failure) {
            pendingPermission.answer(AcpListener.PermissionDecision.CANCELLED);
        }
    }

    private void incomingQuestionRequest(final Object id, final Map<String, Object> params) {
        final String sessionId = AcpPayloadCodec.safeSessionId(params.get("sessionId"));
        if (sessionId == null) {
            host.sendError(id, -32602L, "Invalid session id");
            return;
        }
        final AcpQuestion.Request parsed = AcpQuestion.fromRequestParams(params);
        if (parsed.items().isEmpty()) {
            host.sendError(id, -32602L, "Question request contains no items");
            return;
        }
        if (permissionRequests.size() >= 9) {
            host.sendResult(id, AcpQuestion.toResponseResult(AcpQuestion.Response.CANCELLED));
            return;
        }
        final AcpPermissionCancellation scope = permissionScope(sessionId, false);
        if (scope == null) {
            host.sendResult(id, AcpQuestion.toResponseResult(AcpQuestion.Response.CANCELLED));
            return;
        }
        final PendingQuestion pendingQuestion = new PendingQuestion(id, sessionId, parsed, scope);
        if (permissionRequests.putIfAbsent(id, pendingQuestion) != null) {
            host.fail(new AcpException("duplicate question request id"));
            return;
        }
        pendingQuestion.register();
        if (pendingQuestion.answered.get()) return;
        try {
            permissionExecutor.execute(pendingQuestion.work);
            if (pendingQuestion.answered.get()) permissionExecutor.remove(pendingQuestion.work);
        } catch (RejectedExecutionException failure) {
            pendingQuestion.answer(AcpQuestion.Response.CANCELLED);
        }
    }

    AcpPermissionCancellation permissionScope(final String sessionId, final boolean replace) {
        final AcpPermissionCancellation previous;
        final AcpPermissionCancellation scope;
        synchronized (permissionScopes) {
            if (host.isClosed()) return null;
            previous = permissionScopes.get(sessionId);
            if (!replace && previous != null) return previous;
            if (previous == null && permissionScopes.size() >= maxPendingScopes) return null;
            scope = new AcpPermissionCancellation();
            permissionScopes.put(sessionId, scope);
        }
        if (previous != null) previous.cancel();
        return scope;
    }

    void cancelPermissions(final String sessionId) {
        final AcpPermissionCancellation scope = permissionScopes.get(sessionId);
        if (scope != null) scope.cancel();
    }

    void cancelAllPermissions() {
        permissionScopes.values().forEach(AcpPermissionCancellation::cancel);
    }

    void cancelAllAndShutdown() {
        cancelAllPermissions();
        permissionExecutor.shutdownNow();
    }

    private void sendCancelledPermission(final Object id) {
        host.sendResult(id, Map.of("outcome", Map.of("outcome", "cancelled")));
    }

    private void answerQuestion(final PendingQuestion pendingQuestion) {
        if (pendingQuestion.answered.get()) return;
        try {
            pendingQuestion.answer(Objects.requireNonNullElse(
                    host.listener().question(host.client(), pendingQuestion.sessionId, pendingQuestion.request),
                    AcpQuestion.Response.CANCELLED));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            pendingQuestion.answer(AcpQuestion.Response.CANCELLED);
        }
    }

    private void answerPermission(final PendingPermission pendingPermission) {
        if (pendingPermission.answered.get()) return;
        try {
            pendingPermission.answer(Objects.requireNonNullElse(
                    host.listener().permission(host.client(), pendingPermission.sessionId, pendingPermission.request),
                    AcpListener.PermissionDecision.CANCELLED));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            pendingPermission.answer(AcpListener.PermissionDecision.CANCELLED);
        }
    }

    private final class PendingPermission {
        final Object id;
        final String sessionId;
        final AcpListener.PermissionRequest request;
        final AcpPermissionCancellation scope;
        final AtomicBoolean answered = new AtomicBoolean();
        final Runnable work;
        volatile AcpPermissionCancellation.Registration scopeRegistration;

        PendingPermission(
                final Object id,
                final String sessionId,
                final AcpListener.PermissionRequest request,
                final AcpPermissionCancellation scope) {
            this.id = id;
            this.sessionId = sessionId;
            this.request = request;
            this.scope = scope;
            this.work = () -> answerPermission(this);
        }

        void register() {
            request.cancellation().onCancel(() -> answer(AcpListener.PermissionDecision.CANCELLED));
            scopeRegistration = scope.onCancel(request.cancellation()::cancel);
            if (answered.get()) scopeRegistration.close();
        }

        void answer(AcpListener.PermissionDecision decision) {
            if (!answered.compareAndSet(false, true)) return;
            permissionRequests.remove(id, this);
            permissionExecutor.remove(work);
            if (scopeRegistration != null) scopeRegistration.close();
            if (scope.isCancelled() || request.cancellation().isCancelled()) {
                decision = AcpListener.PermissionDecision.CANCELLED;
            }
            request.cancellation().cancel();
            if (host.isClosed()) return;
            final String optionId =
                    switch (decision) {
                        case ALLOW_ONCE -> request.options().allowOnce();
                        case ALLOW_ALWAYS ->
                            request.options().allowAlways() != null
                                    ? request.options().allowAlways()
                                    : request.options().allowOnce();
                        case REJECT_ONCE -> request.options().rejectOnce();
                        case CANCELLED -> null;
                    };
            final Map<String, Object> outcome = optionId == null
                    ? Map.of("outcome", "cancelled")
                    : Map.of("outcome", "selected", "optionId", optionId);
            host.sendResult(id, Map.of("outcome", outcome));
        }
    }

    private final class PendingQuestion {
        final Object id;
        final String sessionId;
        final AcpQuestion.Request request;
        final AcpPermissionCancellation scope;
        final AtomicBoolean answered = new AtomicBoolean();
        final Runnable work;
        volatile AcpPermissionCancellation.Registration scopeRegistration;

        PendingQuestion(
                final Object id,
                final String sessionId,
                final AcpQuestion.Request request,
                final AcpPermissionCancellation scope) {
            this.id = id;
            this.sessionId = sessionId;
            this.request = request;
            this.scope = scope;
            this.work = () -> answerQuestion(this);
        }

        void register() {
            request.cancellation().onCancel(() -> answer(AcpQuestion.Response.CANCELLED));
            scopeRegistration = scope.onCancel(request.cancellation()::cancel);
            if (answered.get()) scopeRegistration.close();
        }

        void answer(AcpQuestion.Response response) {
            if (!answered.compareAndSet(false, true)) return;
            permissionRequests.remove(id, this);
            permissionExecutor.remove(work);
            if (scopeRegistration != null) scopeRegistration.close();
            if (scope.isCancelled() || request.cancellation().isCancelled() || response == null) {
                response = AcpQuestion.Response.CANCELLED;
            }
            request.cancellation().cancel();
            if (host.isClosed()) return;
            host.sendResult(id, AcpQuestion.toResponseResult(response));
        }
    }
}
