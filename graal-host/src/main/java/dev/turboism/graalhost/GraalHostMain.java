package dev.turboism.graalhost;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.sdk.io.BoundedLineReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Persistent Turboism Graal execution process.
 *
 * <p>Protocol transport is newline-delimited JSON. Standard output is protocol-only;
 * guest stdout/stderr is captured and returned in terminal execution messages.</p>
 */
public final class GraalHostMain {

    static final int PROTOCOL_VERSION = 1;
    /** Characters per kibibyte, used to state protocol limits in readable units. */
    private static final int CHARS_PER_KIB = 1024;

    private static final int MAX_MESSAGE_CHARS = 4 * CHARS_PER_KIB * CHARS_PER_KIB;
    private static final int MAX_SOURCE_KIB = 384;
    private static final int MAX_SOURCE_CHARS = MAX_SOURCE_KIB * CHARS_PER_KIB;
    private static final int EXECUTION_QUEUE_CAPACITY = 32;
    private static final Duration HOST_CALL_TIMEOUT = Duration.ofSeconds(30);
    /** Largest accepted execution identifier, in characters. */
    private static final int MAX_EXECUTION_ID_CHARS = 128;
    /** Largest accepted host operation name, in characters. */
    private static final int MAX_OPERATION_NAME_CHARS = 256;
    /** Largest accepted host call payload, in characters. */
    private static final int MAX_HOST_CALL_PAYLOAD_CHARS = 512 * CHARS_PER_KIB;
    /** Largest accepted script argument count. */
    private static final int MAX_ARGUMENT_COUNT = 64;

    private static final int MAX_ARGUMENT_KEY_CHARS = 128;
    private static final int MAX_ARGUMENT_VALUE_CHARS = 4096;
    /** Largest failure detail copied into a protocol message, in characters. */
    private static final int MAX_ERROR_DETAIL_CHARS = 1024;
    /** Grace period that lets running executions stop during shutdown. */
    private static final long SHUTDOWN_GRACE_SECONDS = 2L;

    private static final String EXECUTION_THREAD_NAME = "turboism-graal-execution";

    private final ObjectMapper mapper = new ObjectMapper();
    private final BoundedLineReader input;
    private final BufferedWriter output;
    private final ReflectiveGraalJsRuntime runtime = new ReflectiveGraalJsRuntime(mapper);
    private final Runnable beforeExecution;
    private final ThreadPoolExecutor executions;
    private final Map<String, ReflectiveGraalJsRuntime.ExecutionControl> active = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<String>> hostCalls = new ConcurrentHashMap<>();
    private final Map<String, Runnable> queuedExecutions = new ConcurrentHashMap<>();
    private final AtomicInteger callSequence = new AtomicInteger(1);
    private volatile boolean closing;

    public GraalHostMain() {
        this(System.in, System.out);
    }

    GraalHostMain(final InputStream input, final OutputStream output) {
        this(input, output, () -> {});
    }

    GraalHostMain(final InputStream input, final OutputStream output, final Runnable beforeExecution) {
        this.input = new BoundedLineReader(
                new InputStreamReader(Objects.requireNonNull(input, "input"), StandardCharsets.UTF_8),
                MAX_MESSAGE_CHARS);
        this.output = new BufferedWriter(
                new OutputStreamWriter(Objects.requireNonNull(output, "output"), StandardCharsets.UTF_8));
        this.beforeExecution = Objects.requireNonNull(beforeExecution, "beforeExecution");
        this.executions = new ThreadPoolExecutor(
                1,
                1,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(EXECUTION_QUEUE_CAPACITY),
                runnable -> {
                    final Thread thread = new Thread(
                            () -> {
                                this.beforeExecution.run();
                                runnable.run();
                            },
                            EXECUTION_THREAD_NAME);
                    thread.setDaemon(false);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    /** Runs the Graal-side host loop until the launcher closes the connection. */
    public static void main(final String[] args) throws Exception {
        new GraalHostMain().run();
    }

    void run() throws Exception {
        send(ready());
        try {
            while (!closing) {
                final String line;
                try {
                    line = input.readLine();
                } catch (BoundedLineReader.LineTooLongException oversized) {
                    send(protocolFailure("MESSAGE_TOO_LARGE", "Protocol message exceeded the size limit."));
                    closing = true;
                    break;
                }
                if (line == null) {
                    break;
                }
                if (line.isBlank()) {
                    continue;
                }
                final JsonNode message;
                try {
                    message = mapper.readTree(line);
                } catch (IOException malformed) {
                    send(protocolFailure("INVALID_JSON", "Malformed protocol JSON."));
                    continue;
                }
                handle(message);
            }
        } finally {
            closing = true;
            active.forEach((executionId, control) -> {
                runtime.cancel(control);
                settleHostCalls(executionId, new ExecutionCancelledException());
            });
            active.clear();
            queuedExecutions.clear();
            executions.shutdownNow();
            executions.awaitTermination(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS);
            hostCalls
                    .values()
                    .forEach(future ->
                            future.completeExceptionally(new IllegalStateException("Graal host is shutting down")));
            hostCalls.clear();
            runtime.close();
        }
    }

    private void handle(final JsonNode message) throws IOException {
        final String type = text(message, "type");
        switch (type) {
            case "RUN" -> scheduleRun(message);
            case "CANCEL" -> cancel(message);
            case "HOST_RESULT" -> hostResult(message);
            case "HOST_ERROR" -> hostError(message);
            case "PING" -> send(simple("PONG"));
            case "SHUTDOWN" -> closing = true;
            default -> send(protocolFailure("UNKNOWN_MESSAGE", "Unknown protocol message type: " + type));
        }
    }

    private void scheduleRun(final JsonNode message) throws IOException {
        final String executionId = text(message, "executionId");
        final String scriptId = text(message, "scriptId");
        final String source = text(message, "source");
        if (executionId.isBlank() || executionId.length() > MAX_EXECUTION_ID_CHARS) {
            send(executionFailure(executionId, "FAILED", "INVALID_EXECUTION_ID", "Invalid execution id.", ""));
            return;
        }
        if (source.length() > MAX_SOURCE_CHARS) {
            send(executionFailure(
                    executionId,
                    "FAILED",
                    "SCRIPT_TOO_LARGE",
                    "Script source exceeded " + MAX_SOURCE_KIB + " KiB.",
                    ""));
            return;
        }
        final Map<String, String> arguments;
        try {
            arguments = arguments(message.path("arguments"));
        } catch (IllegalArgumentException invalid) {
            send(executionFailure(executionId, "FAILED", "INVALID_ARGUMENTS", invalid.getMessage(), ""));
            return;
        }
        final ReflectiveGraalJsRuntime.ExecutionControl control = new ReflectiveGraalJsRuntime.ExecutionControl();
        if (active.putIfAbsent(executionId, control) != null) {
            send(executionFailure(executionId, "FAILED", "DUPLICATE_EXECUTION", "Execution id is already active.", ""));
            return;
        }
        final Runnable task = new ExecutionTask(executionId, scriptId, source, arguments, control);
        queuedExecutions.put(executionId, task);
        try {
            executions.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException full) {
            queuedExecutions.remove(executionId, task);
            active.remove(executionId, control);
            send(executionFailure(
                    executionId,
                    "REJECTED",
                    "GRAAL_HOST_EXECUTION_QUEUE_FULL",
                    "Graal host execution queue is full.",
                    ""));
        }
    }

    private void execute(
            final String executionId,
            final String scriptId,
            final String source,
            final Map<String, String> arguments,
            final ReflectiveGraalJsRuntime.ExecutionControl control) {
        try {
            final ReflectiveGraalJsRuntime.ExecutionResult result = runtime.execute(
                    source,
                    arguments,
                    (operation, payloadJson) -> callHost(executionId, operation, payloadJson),
                    control);
            final ObjectNode message;
            if (result.status() == ReflectiveGraalJsRuntime.Status.SUCCEEDED) {
                message = mapper.createObjectNode();
                message.put("type", "COMPLETE");
                message.put("executionId", executionId);
                message.put("scriptId", scriptId);
                message.put("status", "SUCCEEDED");
                message.put("output", result.output());
            } else {
                message = executionFailure(
                        executionId, result.status().name(), result.code(), result.message(), result.output());
                message.put("scriptId", scriptId);
            }
            send(message);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            try {
                send(executionFailure(
                        executionId,
                        "FAILED",
                        "GRAAL_HOST_EXECUTION_FAILED",
                        safeMessage(failure, "Graal host execution failed."),
                        ""));
            } catch (IOException ignored) {
                closing = true;
            }
        } finally {
            active.remove(executionId, control);
            settleHostCalls(executionId, new ExecutionCancelledException());
        }
    }

    private String callHost(final String executionId, final String operation, final String payloadJson)
            throws Exception {
        if (operation == null || operation.isBlank() || operation.length() > MAX_OPERATION_NAME_CHARS) {
            throw new IllegalArgumentException("Invalid host operation");
        }
        if (payloadJson == null || payloadJson.length() > MAX_HOST_CALL_PAYLOAD_CHARS) {
            throw new IllegalArgumentException("Host call payload exceeded the size limit");
        }
        final ReflectiveGraalJsRuntime.ExecutionControl control = active.get(executionId);
        if (closing || control == null || control.cancelRequested()) {
            throw new ExecutionCancelledException();
        }
        final String callId = executionId + ":" + callSequence.getAndIncrement();
        final CompletableFuture<String> future = new CompletableFuture<>();
        hostCalls.put(callId, future);
        final ObjectNode request = mapper.createObjectNode();
        request.put("type", "HOST_CALL");
        request.put("executionId", executionId);
        request.put("callId", callId);
        request.put("operation", operation);
        request.put("payload", payloadJson);
        try {
            if (closing || control.cancelRequested() || active.get(executionId) != control) {
                throw new ExecutionCancelledException();
            }
            send(request);
            return future.get(HOST_CALL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            throw new IllegalStateException("Timed out waiting for Turboism host operation " + operation, timeout);
        } catch (ExecutionException failed) {
            final Throwable cause = failed.getCause();
            if (cause instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("Host call failed", cause);
        } finally {
            hostCalls.remove(callId, future);
        }
    }

    private void hostResult(final JsonNode message) {
        final String callId = text(message, "callId");
        final CompletableFuture<String> future = hostCalls.remove(callId);
        if (future != null) {
            future.complete(text(message, "result"));
        }
    }

    private void hostError(final JsonNode message) {
        final String callId = text(message, "callId");
        final CompletableFuture<String> future = hostCalls.remove(callId);
        if (future != null) {
            future.completeExceptionally(new HostCallException(text(message, "code"), text(message, "message")));
        }
    }

    private void cancel(final JsonNode message) {
        final String executionId = text(message, "executionId");
        final ReflectiveGraalJsRuntime.ExecutionControl control = active.get(executionId);
        if (control == null) {
            return;
        }
        final Runnable queued = queuedExecutions.remove(executionId);
        if (queued instanceof ExecutionTask task) {
            active.remove(executionId, control);
            runtime.cancel(control);
            settleHostCalls(executionId, new ExecutionCancelledException());
            executions.remove(task);
            task.sendCancelled();
            return;
        }
        if (active.remove(executionId, control)) {
            runtime.cancel(control);
            settleHostCalls(executionId, new ExecutionCancelledException());
        }
    }

    private void settleHostCalls(final String executionId, final Throwable failure) {
        final String prefix = executionId + ":";
        hostCalls.forEach((callId, future) -> {
            if (callId.startsWith(prefix) && hostCalls.remove(callId, future)) {
                future.completeExceptionally(failure);
            }
        });
    }

    private final class ExecutionTask implements Runnable {
        private final String executionId;
        private final String scriptId;
        private final String source;
        private final Map<String, String> arguments;
        private final ReflectiveGraalJsRuntime.ExecutionControl control;
        private final AtomicBoolean consumed = new AtomicBoolean(false);

        private ExecutionTask(
                final String executionId,
                final String scriptId,
                final String source,
                final Map<String, String> arguments,
                final ReflectiveGraalJsRuntime.ExecutionControl control) {
            this.executionId = executionId;
            this.scriptId = scriptId;
            this.source = source;
            this.arguments = arguments;
            this.control = control;
        }

        @Override
        public void run() {
            if (!queuedExecutions.remove(executionId, this) || !consumed.compareAndSet(false, true)) {
                return;
            }
            execute(executionId, scriptId, source, arguments, control);
        }

        private void sendCancelled() {
            if (!consumed.compareAndSet(false, true)) {
                return;
            }
            try {
                send(executionFailure(
                        executionId,
                        "CANCELLED",
                        "SCRIPT_CANCELLED",
                        "Script execution was cancelled before it started.",
                        ""));
            } catch (IOException failure) {
                closing = true;
            }
        }
    }

    private ObjectNode ready() {
        final ReflectiveGraalJsRuntime.Availability availability = runtime.availability();
        final ObjectNode node = mapper.createObjectNode();
        node.put("type", "READY");
        node.put("protocolVersion", PROTOCOL_VERSION);
        node.put("graalAvailable", availability.available());
        node.put("detail", availability.detail());
        node.put("javaVersion", System.getProperty("java.version", "unknown"));
        node.put("javaVmName", System.getProperty("java.vm.name", "unknown"));
        return node;
    }

    private ObjectNode simple(final String type) {
        final ObjectNode node = mapper.createObjectNode();
        node.put("type", type);
        node.put("protocolVersion", PROTOCOL_VERSION);
        return node;
    }

    private ObjectNode protocolFailure(final String code, final String message) {
        final ObjectNode node = simple("PROTOCOL_ERROR");
        node.put("code", code);
        node.put("message", message);
        return node;
    }

    private ObjectNode executionFailure(
            final String executionId,
            final String status,
            final String code,
            final String message,
            final String outputText) {
        final ObjectNode node = mapper.createObjectNode();
        node.put("type", "FAILED");
        node.put("executionId", executionId == null ? "" : executionId);
        node.put("status", status);
        node.put("code", code);
        node.put("message", message);
        node.put("output", outputText == null ? "" : outputText);
        return node;
    }

    private synchronized void send(final JsonNode message) throws IOException {
        final String encoded = mapper.writeValueAsString(message);
        if (encoded.length() > MAX_MESSAGE_CHARS) {
            throw new IOException("Outgoing protocol message exceeded the size limit");
        }
        output.write(encoded);
        output.newLine();
        output.flush();
    }

    private static Map<String, String> arguments(final JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject() || node.size() > MAX_ARGUMENT_COUNT) {
            throw new IllegalArgumentException(
                    "Script arguments must be an object with at most " + MAX_ARGUMENT_COUNT + " entries.");
        }
        final Map<String, String> result = new HashMap<>();
        node.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isTextual()) {
                throw new IllegalArgumentException("Script argument values must be strings.");
            }
            final String key = entry.getKey();
            final String value = entry.getValue().textValue();
            if (key.isBlank() || key.length() > MAX_ARGUMENT_KEY_CHARS || value.length() > MAX_ARGUMENT_VALUE_CHARS) {
                throw new IllegalArgumentException("Script argument exceeded the size limit.");
            }
            result.put(key, value);
        });
        return Map.copyOf(result);
    }

    private static String text(final JsonNode node, final String field) {
        if (node == null) {
            return "";
        }
        final JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : "";
    }

    private static String safeMessage(final Throwable failure, final String fallback) {
        if (failure == null
                || failure.getMessage() == null
                || failure.getMessage().isBlank()) {
            return fallback;
        }
        final String normalized =
                failure.getMessage().replace('\r', ' ').replace('\n', ' ').trim();
        return normalized.length() <= MAX_ERROR_DETAIL_CHARS
                ? normalized
                : normalized.substring(0, MAX_ERROR_DETAIL_CHARS);
    }

    static final class ExecutionCancelledException extends Exception {
        private ExecutionCancelledException() {
            super("Script execution was cancelled.");
        }
    }

    static final class HostCallException extends Exception {
        private final String code;

        HostCallException(final String code, final String message) {
            super(Objects.requireNonNullElse(message, "Host call failed."));
            this.code = code == null || code.isBlank() ? "HOST_CALL_FAILED" : code;
        }

        String code() {
            return code;
        }
    }
}
