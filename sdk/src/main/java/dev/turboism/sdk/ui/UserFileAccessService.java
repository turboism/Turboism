package dev.turboism.sdk.ui;

import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Mediated access to files outside plugin storage, granted only by an explicit
 * user choice.
 *
 * <p>A plugin never names a path: it submits a {@link UserFileRequest}, the
 * runtime shows the chooser, and a granted {@link UserFileHandle} is the only
 * capability that the read and write methods accept. Every operation is
 * asynchronous and reports failure as an error value in the result rather than
 * as an exception, so a denied, expired, revoked, or foreign handle surfaces as
 * a {@link UserFileError} rather than a throw.</p>
 */
public interface UserFileAccessService {
    /**
     * Reads layer metadata from an authorized 8-bit PSD of at most 1 GiB.
     * The caller must resolve ArtMesh bindings against the active model.
     *
     * @param handle the handle
     * @return the read PSD layers
     */
    default CompletionStage<UserFileReadResult<List<PsdLayerSnapshot>>> readPsdLayers(UserFileHandle handle) {
        return CompletableFuture.completedFuture(new UserFileReadResult<>(
                Optional.empty(),
                Optional.of(new UserFileError(
                        UserFileErrorCode.RUNTIME_UNAVAILABLE, "PSD metadata access requires runtime support")),
                false));
    }

    /**
     * Shows the user chooser for {@code request} and completes with the granted handle or the
     * reason none was granted.
     *
     * @param request the request
     * @return the request
     */
    CompletionStage<UserFileRequestResult> request(UserFileRequest request);

    /**
     * Shows the user chooser for a bundle-scoped write {@code request} whose {@link UserFileRequest#mode()}
     * is {@link UserFileMode#WRITE}. A granted handle reports {@link UserFileHandle#isBundleGrant()}
     * as {@code true} and authorizes multi-file bundle output (for example {@code EXPORT_EMBEDDED_MODEL})
     * strictly inside the user-chosen target directory.
     *
     * @param request the bundle-scoped write request; must have {@link UserFileMode#WRITE}
     * @return a completion stage yielding the chooser outcome and granted bundle-scoped handle, or the reason none was granted
     */
    default CompletionStage<UserFileRequestResult> requestBundleWrite(final UserFileRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        if (request.mode() != UserFileMode.WRITE) {
            throw new IllegalArgumentException("bundle write requests require UserFileMode.WRITE");
        }
        return CompletableFuture.completedFuture(new UserFileRequestResult(
                UserFileRequestStatus.UNAVAILABLE,
                Optional.empty(),
                Optional.of(new UserFileError(
                        UserFileErrorCode.RUNTIME_UNAVAILABLE,
                        "bundle-scoped user file write is not supported by this service"))));
    }

    /**
     * Reads up to {@code maxBytes} of the handle's file as UTF-8 text, asynchronously.
     *
     * @param handle the handle
     * @param maxBytes the max bytes
     * @return the read utf 8
     */
    CompletionStage<UserFileReadResult<String>> readUtf8(UserFileHandle handle, int maxBytes);

    /**
     * Reads at most {@code maxBytes} bytes, with a maximum request of 16 MiB.
     * A larger file returns a bounded value with {@code truncated=true}; a
     * request above this limit returns {@link UserFileErrorCode#SIZE_LIMIT_EXCEEDED}.
     *
     * @param handle the handle
     * @param maxBytes the max bytes
     * @return the read bytes
     */
    CompletionStage<UserFileReadResult<byte[]>> readBytes(UserFileHandle handle, int maxBytes);

    /**
     * Reads at most {@code maxBytes} bytes from the handle's file, with a maximum
     * request limit of 128 MiB (134,217,728 bytes).
     *
     * <p>A larger file returns a bounded value with {@code truncated=true}; a
     * request above this 128 MiB limit returns {@link UserFileErrorCode#SIZE_LIMIT_EXCEEDED}.</p>
     *
     * <p>The default implementation provides backward compatibility: requests up to
     * 16 MiB delegate to {@link #readBytes(UserFileHandle, int)}, while requests
     * above 16 MiB complete with a structured unsupported error
     * ({@link UserFileErrorCode#RUNTIME_UNAVAILABLE}). Runtimes supporting higher
     * limits override this method.</p>
     *
     * @param handle the granted user-file handle
     * @param maxBytes the maximum number of bytes to read, up to 134,217,728 (128 MiB)
     * @return a completion stage with the read result or structured error
     */
    default CompletionStage<UserFileReadResult<byte[]>> readBytesBounded(
            final UserFileHandle handle, final int maxBytes) {
        if (maxBytes <= UserFileContracts.MAX_LEGACY_READ_BYTES) {
            return readBytes(handle, maxBytes);
        }
        return CompletableFuture.completedFuture(new UserFileReadResult<>(
                Optional.empty(),
                Optional.of(new UserFileError(
                        UserFileErrorCode.RUNTIME_UNAVAILABLE,
                        "user file bounded read above 16 MiB is not supported by this service")),
                false));
    }

    /**
     * Atomically replaces the handle's file content with {@code content} as UTF-8,
     * asynchronously.
     *
     * @param handle the handle
     * @param content the content
     * @return the write utf 8 atomic
     */
    CompletionStage<UserFileWriteResult> writeUtf8Atomic(UserFileHandle handle, String content);

    /**
     * Atomically replaces the handle's file content with {@code content}, asynchronously.
     *
     * @param handle the handle
     * @param content the content
     * @return the write bytes atomic
     */
    CompletionStage<UserFileWriteResult> writeBytesAtomic(UserFileHandle handle, byte[] content);

    /**
     * Atomically replaces one authorized WRITE target within an explicit byte budget.
     * The budget must be positive and at most 128 MiB; content may be empty.
     * The runtime takes an immutable copy before asynchronous I/O and retains the existing
     * grant, permission, lifetime and atomic-replace checks. This operation does not create
     * a grant or accept a path. A false result guarantees the target was left unchanged.
     *
     * <p>The compatibility default delegates budgets up to 8 MiB to the original writer;
     * larger budgets fail closed as unsupported. It does not raise the original writer's limit.
     *
     * @param handle the handle
     * @param content the content
     * @param maxBytes the max bytes
     * @return the write bytes atomic bounded
     */
    default CompletionStage<UserFileWriteResult> writeBytesAtomicBounded(
            final UserFileHandle handle, final byte[] content, final int maxBytes) {
        java.util.Objects.requireNonNull(content, "content");
        if (maxBytes < 1) throw new IllegalArgumentException("maxBytes must be positive");
        if (maxBytes > UserFileContracts.MAX_BOUNDED_WRITE_BYTES || content.length > maxBytes)
            return CompletableFuture.completedFuture(new UserFileWriteResult(
                    false,
                    Optional.of(new UserFileError(
                            UserFileErrorCode.SIZE_LIMIT_EXCEEDED,
                            "Bounded user-file write exceeds its byte budget."))));
        if (maxBytes <= UserFileContracts.MAX_LEGACY_WRITE_BYTES) return writeBytesAtomic(handle, content);
        return CompletableFuture.completedFuture(new UserFileWriteResult(
                false,
                Optional.of(new UserFileError(
                        UserFileErrorCode.RUNTIME_UNAVAILABLE,
                        "Bounded user-file write above 8 MiB is unavailable."))));
    }

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static UserFileAccessService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: calls that report outcomes complete with the structured unavailability result; and queries report empty results. */
    enum Unavailable implements UserFileAccessService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            return CompletableFuture.completedFuture(new UserFileRequestResult(
                    UserFileRequestStatus.UNAVAILABLE, Optional.empty(), Optional.of(unavailable())));
        }

        @Override
        public CompletionStage<UserFileRequestResult> requestBundleWrite(final UserFileRequest request) {
            java.util.Objects.requireNonNull(request, "request");
            if (request.mode() != UserFileMode.WRITE) {
                throw new IllegalArgumentException("bundle write requests require UserFileMode.WRITE");
            }
            return CompletableFuture.completedFuture(new UserFileRequestResult(
                    UserFileRequestStatus.UNAVAILABLE, Optional.empty(), Optional.of(unavailable())));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.empty(), Optional.of(unavailable()), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.empty(), Optional.of(unavailable()), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytesBounded(
                final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.empty(), Optional.of(unavailable()), false));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(false, Optional.of(unavailable())));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(
                final UserFileHandle handle, final byte[] content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(false, Optional.of(unavailable())));
        }

        private static UserFileError unavailable() {
            return new UserFileError(
                    UserFileErrorCode.RUNTIME_UNAVAILABLE, "user file access service is not available");
        }
    }
}
