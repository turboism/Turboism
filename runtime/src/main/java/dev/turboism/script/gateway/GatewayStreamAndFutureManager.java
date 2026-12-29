package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.config.ConfigRegistrationException;
import dev.turboism.sdk.config.ConfigSchemaValidationException;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.edit.EditCancelledException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPackingException;
import dev.turboism.sdk.plugin.PluginServiceUnavailableException;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Package-private collaborator managing {@code $stream} {@link InputStream} handles,
 * {@code $fut} {@link CompletionStage} wrappers, and structured SDK exception field encoding
 * for {@link PythonSdkGatewaySession}.
 */
final class GatewayStreamAndFutureManager {

    private final PythonSdkGatewaySession session;
    private final String ownerId;
    private final ObjectHandleRegistry handles;
    private final SharedMemoryArena sharedMemory;
    private final PythonSdkGatewaySession.CallbackSender callbackSender;
    private final Map<Long, ManagedStream> openStreams = new ConcurrentHashMap<>();
    private final Map<Long, StreamCloseReason> closedStreams = new ConcurrentHashMap<>();

    GatewayStreamAndFutureManager(
            final PythonSdkGatewaySession session,
            final String ownerId,
            final ObjectHandleRegistry handles,
            final SharedMemoryArena sharedMemory,
            final PythonSdkGatewaySession.CallbackSender callbackSender) {
        this.session = Objects.requireNonNull(session, "session");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.sharedMemory = sharedMemory;
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
    }

    void closeAllStreams() {
        for (Map.Entry<Long, ManagedStream> entry : openStreams.entrySet()) {
            closedStreams.put(entry.getKey(), StreamCloseReason.EXPLICIT);
            entry.getValue().closeQuietly();
        }
        openStreams.clear();
        closedStreams.clear();
    }

    boolean handleFutureCancel(final long futureHandleId) {
        final Object resolved = handles.resolve(ownerId, futureHandleId);
        if (resolved instanceof CompletableFuture<?> cf) {
            return cf.cancel(true);
        }
        if (resolved instanceof CompletionStage<?> stage) {
            return stage.toCompletableFuture().cancel(true);
        }
        throw new IllegalArgumentException("Handle " + futureHandleId + " is not an async CompletionStage future");
    }

    Object handleStreamRead(final long streamHandleId, final int maxBytes) throws Exception {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("Stream read size must be positive: " + maxBytes);
        }
        if (maxBytes > PythonSdkGatewaySession.MAX_STREAM_CHUNK_BYTES) {
            throw new IllegalArgumentException("Stream read size exceeds maximum of "
                    + PythonSdkGatewaySession.MAX_STREAM_CHUNK_BYTES + " bytes: " + maxBytes);
        }
        final ManagedStream managed = openStreams.get(streamHandleId);
        if (managed == null) {
            final StreamCloseReason reason = closedStreams.get(streamHandleId);
            if (reason == StreamCloseReason.EOF) {
                return new byte[0];
            }
            if (reason == StreamCloseReason.EXPLICIT) {
                throw new IllegalStateException("SDK stream handle is closed: " + streamHandleId);
            }
            throw new IllegalArgumentException("Unknown or cross-owner SDK stream handle: " + streamHandleId);
        }
        handles.resolve(ownerId, streamHandleId);
        final int readLimit = sharedMemory != null ? Math.min(maxBytes, sharedMemory.capacity()) : maxBytes;
        final byte[] chunk;
        boolean reachedEof = false;
        synchronized (managed) {
            if (managed.isClosed()) {
                final StreamCloseReason reason = closedStreams.get(streamHandleId);
                if (reason == StreamCloseReason.EOF) {
                    return new byte[0];
                }
                throw new IllegalStateException("SDK stream handle is closed: " + streamHandleId);
            }
            chunk = managed.stream.readNBytes(readLimit);
            if (chunk.length < readLimit) {
                reachedEof = true;
                closedStreams.put(streamHandleId, StreamCloseReason.EOF);
                openStreams.remove(streamHandleId, managed);
            }
        }
        if (reachedEof) {
            handles.release(ownerId, streamHandleId);
            managed.closeQuietly();
        }
        if (chunk.length == 0) {
            return chunk;
        }
        return session.toWire(chunk);
    }

    boolean handleStreamClose(final long streamHandleId) {
        final ManagedStream managed = openStreams.remove(streamHandleId);
        if (managed != null) {
            closedStreams.put(streamHandleId, StreamCloseReason.EXPLICIT);
            handles.release(ownerId, streamHandleId);
            managed.closeQuietly();
            return true;
        }
        if (closedStreams.containsKey(streamHandleId)) {
            closedStreams.put(streamHandleId, StreamCloseReason.EXPLICIT);
            return false;
        }
        throw new IllegalArgumentException("Unknown or cross-owner SDK stream handle: " + streamHandleId);
    }

    Map<String, Object> registerStreamHandle(final InputStream stream) {
        final ManagedStream managed = new ManagedStream(stream);
        final AtomicLong handleIdBox = new AtomicLong(-1L);
        final long handleId = handles.register(ownerId, stream, InputStream.class.getName(), null, () -> {
            final long id = handleIdBox.get();
            if (id >= 0L) {
                openStreams.remove(id, managed);
                closedStreams.putIfAbsent(id, StreamCloseReason.EXPLICIT);
            }
            managed.closeQuietly();
        });
        handleIdBox.set(handleId);
        openStreams.put(handleId, managed);
        if (handles.ownerOf(handleId) == null) {
            openStreams.remove(handleId, managed);
            managed.closeQuietly();
        }
        return Map.of("$stream", handleId, "chunkSize", PythonSdkGatewaySession.DEFAULT_STREAM_CHUNK_BYTES);
    }

    Map<String, Object> wrapCompletionStage(final CompletionStage<?> stage) throws Exception {
        final HandleCapabilityScope capturedScope =
                session.components().invocationPermissions.currentCapabilityScope();
        final CompletableFuture<?> cf = stage.toCompletableFuture();
        final long futureHandleId = handles.register(ownerId, cf, CompletionStage.class.getName());
        if (cf.isDone()) {
            final Map<String, Object> out = new LinkedHashMap<>(6);
            out.put("$fut", futureHandleId);
            out.put("done", Boolean.TRUE);
            if (cf.isCompletedExceptionally()) {
                Throwable cause;
                try {
                    cf.join();
                    cause = new IllegalStateException("Async operation failed");
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    cause = unwrapCompletionThrowable(failure);
                }
                out.put("ok", Boolean.FALSE);
                out.put("err", buildWireFutureError(cause));
            } else {
                out.put("ok", Boolean.TRUE);
                out.put("v", session.withCapabilityScope(capturedScope, () -> session.toWire(cf.getNow(null))));
            }
            return out;
        }
        cf.whenComplete((val, err) -> {
            if (err == null) {
                try {
                    final Object wireVal = session.withCapabilityScope(capturedScope, () -> session.toWire(val));
                    callbackSender.sendFutureCompleted(futureHandleId, true, wireVal, null);
                } catch (Throwable encodeErr) {
                    FatalErrors.rethrowIfFatal(encodeErr);
                    callbackSender.sendFutureCompleted(futureHandleId, false, null, buildWireFutureError(encodeErr));
                }
            } else {
                final Throwable cause = unwrapCompletionThrowable(err);
                callbackSender.sendFutureCompleted(futureHandleId, false, null, buildWireFutureError(cause));
            }
        });
        return Map.of("$fut", futureHandleId, "done", Boolean.FALSE);
    }

    private static Throwable unwrapCompletionThrowable(final Throwable err) {
        Throwable cur = err;
        while ((cur instanceof CompletionException || cur instanceof ExecutionException) && cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }

    private Map<String, Object> buildWireFutureError(final Throwable cause) {
        final Map<String, Object> err = new LinkedHashMap<>(6);
        final String code = cause instanceof CancellationException ? "FUTURE_CANCELLED" : "SDK_CALL_FAILED";
        final String msg = cause.getMessage() != null && !cause.getMessage().isBlank()
                ? cause.getMessage()
                : cause.getClass().getSimpleName();
        err.put("code", code);
        err.put("msg", msg);
        err.put("type", cause.getClass().getName());
        final Map<String, Object> fields = encodeExceptionFields(cause);
        if (!fields.isEmpty()) {
            err.put("fields", fields);
        }
        return err;
    }

    Map<String, Object> encodeExceptionFields(final Throwable failure) {
        if (failure == null) {
            return Map.of();
        }
        try {
            if (failure instanceof CubismServiceException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(6);
                fields.put("code", session.toWire(ex.code()));
                fields.put("message", session.toWire(ex.message()));
                if (failure instanceof EditCancelledException cancelled) {
                    fields.put("source", session.toWire(cancelled.source()));
                }
                return fields;
            }
            if (failure instanceof ModelObjectOperationException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(4);
                fields.put("code", session.toWire(ex.code()));
                fields.put("committed_reference", session.toWire(ex.committedReference()));
                return fields;
            }
            if (failure instanceof ConfigRegistrationException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(2);
                fields.put("error", session.toWire(ex.error()));
                return fields;
            }
            if (failure instanceof ConfigSchemaValidationException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(2);
                fields.put("error", session.toWire(ex.error()));
                return fields;
            }
            if (failure instanceof CubismEditorApiUnavailableException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(6);
                fields.put("api_id", session.toWire(ex.apiId()));
                fields.put("active_version", session.toWire(ex.activeVersion()));
                fields.put("supported_versions", session.toWire(ex.supportedVersions()));
                return fields;
            }
            if (failure instanceof TextureAtlasPackingException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(4);
                fields.put("texture_id", session.toWire(ex.textureId()));
                fields.put("reason", session.toWire(ex.reason()));
                return fields;
            }
            if (failure instanceof PluginServiceUnavailableException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(4);
                fields.put("service_type", session.toWire(ex.serviceType()));
                fields.put("service", session.toWire(ex.service()));
                return fields;
            }
            if (failure instanceof AnimationTimelineEditException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(2);
                fields.put("issues", session.toWire(ex.issues()));
                return fields;
            }
            if (failure instanceof EmptyVertexWeightsException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(2);
                fields.put("vertex_index", session.toWire(ex.vertexIndex()));
                return fields;
            }
        } catch (Throwable encodeFailure) {
            FatalErrors.rethrowIfFatal(encodeFailure);
        }
        return Map.of();
    }

    private enum StreamCloseReason {
        EOF,
        EXPLICIT
    }

    private static final class ManagedStream {
        private final InputStream stream;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private ManagedStream(final InputStream stream) {
            this.stream = Objects.requireNonNull(stream, "stream");
        }

        private boolean isClosed() {
            return closed.get();
        }

        private void closeQuietly() {
            if (closed.compareAndSet(false, true)) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // Best-effort deterministic close on stream release
                }
            }
        }
    }
}
