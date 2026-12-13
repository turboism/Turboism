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
    /** Grace period that lets running executions stop during shutdown. */
    private static final long SHUTDOWN_GRACE_SECONDS = 2L;

    private static final String CALL_ID_SEPARATOR = ":";
    private static final String EMPTY_TEXT = "";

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
                    send(protocolFailure(
                            GraalHostProtocol.ERROR_MESSAGE_TOO_LARGE, "Protocol message exceeded the size limit."));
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
                    send(protocolFailure(GraalHostProtocol.ERROR_INVALID_JSON, "Malformed protocol JSON."));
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
        final String type = text(message, GraalHostProtocol.FIELD_TYPE);
        switch (type) {
            case GraalHostProtocol.TYPE_RUN -> scheduleRun(message);
            case GraalHostProtocol.TYPE_CANCEL -> cancel(message);
            case GraalHostProtocol.TYPE_HOST_RESULT -> hostResult(message);
            case GraalHostProtocol.TYPE_HOST_ERROR -> hostError(message);
            case GraalHostProtocol.TYPE_PING -> send(simple(GraalHostProtocol.TYPE_PONG));
            case GraalHostProtocol.TYPE_SHUTDOWN -> closing = true;
            default ->
                send(protocolFailure(
                        GraalHostProtocol.ERROR_UNKNOWN_MESSAGE, "Unknown protocol message type: " + type));
        }
    }

    private void scheduleRun(final JsonNode message) throws IOException {
        final String executionId = text(message, GraalHostProtocol.FIELD_EXECUTION_ID);
        final String scriptId = text(message, GraalHostProtocol.FIELD_SCRIPT_ID);
        final String source = text(message, GraalHostProtocol.FIELD_SOURCE);
        if (executionId.isBlank() || executionId.length() > MAX_EXECUTION_ID_CHARS) {
            send(executionFailure(
                    executionId,
                    GraalHostProtocol.STATUS_FAILED,
                    GraalHostProtocol.ERROR_INVALID_EXECUTION_ID,
                    "Invalid execution id.",
                    EMPTY_TEXT));
            return;
        }
        if (source.length() > MAX_SOURCE_CHARS) {
            send(executionFailure(
                    executionId,
                    GraalHostProtocol.STATUS_FAILED,
                    GraalHostProtocol.ERROR_SCRIPT_TOO_LARGE,
                    "Script source exceeded " + MAX_SOURCE_KIB + " KiB.",
                    EMPTY_TEXT));
            return;
        }
        final Map<String, String> arguments;
        try {
            arguments = arguments(message.path(GraalHostProtocol.FIELD_ARGUMENTS));
        } catch (IllegalArgumentException invalid) {
            send(executionFailure(
                    executionId,
                    GraalHostProtocol.STATUS_FAILED,
                    GraalHostProtocol.ERROR_INVALID_ARGUMENTS,
                    invalid.getMessage(),
                    EMPTY_TEXT));
            return;
        }
        final ReflectiveGraalJsRuntime.ExecutionControl control = new ReflectiveGraalJsRuntime.ExecutionControl();
        if (active.putIfAbsent(executionId, control) != null) {
            send(executionFailure(
                    executionId,
                    GraalHostProtocol.STATUS_FAILED,
                    GraalHostProtocol.ERROR_DUPLICATE_EXECUTION,
                    "Execution id is already active.",
                    EMPTY_TEXT));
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
                    GraalHostProtocol.STATUS_REJECTED,
                    GraalHostProtocol.ERROR_EXECUTION_QUEUE_FULL,
                    "Graal host execution queue is full.",
                    EMPTY_TEXT));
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
                message.put(GraalHostProtocol.FIELD_TYPE, GraalHostProtocol.TYPE_COMPLETE);
                message.put(GraalHostProtocol.FIELD_EXECUTION_ID, executionId);
                message.put(GraalHostProtocol.FIELD_SCRIPT_ID, scriptId);
                message.put(GraalHostProtocol.FIELD_STATUS, GraalHostProtocol.STATUS_SUCCEEDED);
                message.put(GraalHostProtocol.FIELD_OUTPUT, result.output());
            } else {
                message = executionFailure(
                        executionId, result.status().name(), result.code(), result.message(), result.output());
                message.put(GraalHostProtocol.FIELD_SCRIPT_ID, scriptId);
            }
            send(message);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            try {
                send(executionFailure(
                        executionId,
                        GraalHostProtocol.STATUS_FAILED,
                        GraalHostProtocol.ERROR_EXECUTION_FAILED,
                        GraalHostProtocol.safeMessage(failure, "Graal host execution failed."),
                        EMPTY_TEXT));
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
        final String callId = executionId + CALL_ID_SEPARATOR + callSequence.getAndIncrement();
        final CompletableFuture<String> future = new CompletableFuture<>();
        hostCalls.put(callId, future);
        final ObjectNode request = mapper.createObjectNode();
        request.put(GraalHostProtocol.FIELD_TYPE, GraalHostProtocol.TYPE_HOST_CALL);
        request.put(GraalHostProtocol.FIELD_EXECUTION_ID, executionId);
        request.put(GraalHostProtocol.FIELD_CALL_ID, callId);
        request.put(GraalHostProtocol.FIELD_OPERATION, operation);
        request.put(GraalHostProtocol.FIELD_PAYLOAD, payloadJson);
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
        final String callId = text(message, GraalHostProtocol.FIELD_CALL_ID);
        final CompletableFuture<String> future = hostCalls.remove(callId);
        if (future != null) {
            future.complete(text(message, GraalHostProtocol.FIELD_RESULT));
        }
    }

    private void hostError(final JsonNode message) {
        final String callId = text(message, GraalHostProtocol.FIELD_CALL_ID);
        final CompletableFuture<String> future = hostCalls.remove(callId);
        if (future != null) {
            future.completeExceptionally(new HostCallException(
                    text(message, GraalHostProtocol.FIELD_CODE), text(message, GraalHostProtocol.FIELD_MESSAGE)));
        }
    }

    private void cancel(final JsonNode message) {
        final String executionId = text(message, GraalHostProtocol.FIELD_EXECUTION_ID);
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
        final String prefix = executionId + CALL_ID_SEPARATOR;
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
                        GraalHostProtocol.STATUS_CANCELLED,
                        GraalHostProtocol.ERROR_SCRIPT_CANCELLED,
                        "Script execution was cancelled before it started.",
                        EMPTY_TEXT));
            } catch (IOException failure) {
                closing = true;
            }
        }
    }

    private ObjectNode ready() {
        final ReflectiveGraalJsRuntime.Availability availability = runtime.availability();
        final ObjectNode node = mapper.createObjectNode();
        node.put(GraalHostProtocol.FIELD_TYPE, GraalHostProtocol.TYPE_READY);
        node.put(GraalHostProtocol.FIELD_PROTOCOL_VERSION, PROTOCOL_VERSION);
        node.put(GraalHostProtocol.FIELD_GRAAL_AVAILABLE, availability.available());
        node.put(GraalHostProtocol.FIELD_DETAIL, availability.detail());
        node.put(
                GraalHostProtocol.FIELD_JAVA_VERSION,
                System.getProperty(GraalHostProtocol.PROP_JAVA_VERSION, GraalHostProtocol.UNKNOWN_VALUE));
        node.put(
                GraalHostProtocol.FIELD_JAVA_VM_NAME,
                System.getProperty(GraalHostProtocol.PROP_JAVA_VM_NAME, GraalHostProtocol.UNKNOWN_VALUE));
        return node;
    }

    private ObjectNode simple(final String type) {
        final ObjectNode node = mapper.createObjectNode();
        node.put(GraalHostProtocol.FIELD_TYPE, type);
        node.put(GraalHostProtocol.FIELD_PROTOCOL_VERSION, PROTOCOL_VERSION);
        return node;
    }

    private ObjectNode protocolFailure(final String code, final String message) {
        final ObjectNode node = simple(GraalHostProtocol.TYPE_PROTOCOL_ERROR);
        node.put(GraalHostProtocol.FIELD_CODE, code);
        node.put(GraalHostProtocol.FIELD_MESSAGE, message);
        return node;
    }

    private ObjectNode executionFailure(
            final String executionId,
            final String status,
            final String code,
            final String message,
            final String outputText) {
        final ObjectNode node = mapper.createObjectNode();
        node.put(GraalHostProtocol.FIELD_TYPE, GraalHostProtocol.TYPE_FAILED);
        node.put(GraalHostProtocol.FIELD_EXECUTION_ID, executionId == null ? EMPTY_TEXT : executionId);
        node.put(GraalHostProtocol.FIELD_STATUS, status);
        node.put(GraalHostProtocol.FIELD_CODE, code);
        node.put(GraalHostProtocol.FIELD_MESSAGE, message);
        node.put(GraalHostProtocol.FIELD_OUTPUT, outputText == null ? EMPTY_TEXT : outputText);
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
            return EMPTY_TEXT;
        }
        final JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : EMPTY_TEXT;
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
            this.code = code == null || code.isBlank() ? GraalHostProtocol.ERROR_HOST_CALL_FAILED : code;
        }

        String code() {
            return code;
        }
    }
}
