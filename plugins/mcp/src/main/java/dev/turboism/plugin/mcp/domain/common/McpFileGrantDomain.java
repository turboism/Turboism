package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.ui.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Session capabilities, never paths or serialized native handles. Chooser completion is asynchronous. */
public final class McpFileGrantDomain implements AutoCloseable {
    /** Cross-package constant or field for request. */
    public static final String REQUEST = "turboism.files.request_grant";
    /** Cross-package constant or field for status. */
    public static final String STATUS = "turboism.files.grant_status";
    /** Cross-package constant or field for revoke. */
    public static final String REVOKE = "turboism.files.revoke_grant";

    /** Constant or field for max requests. */
    public static final int MAX_REQUESTS = 128;
    /** Constant or field for ttl. */
    public static final Duration TTL = Duration.ofMinutes(5);

    private final UserFileAccessService files;
    private final McpExecutionBridge execution;
    private final Clock clock;
    private final Consumer<McpJobEvent> jobObserver;
    private final Map<Key, Entry> requests = new LinkedHashMap<>();
    // A revoked/expired chooser still counts until native completion: no dialog-spam via cancellation.
    private Entry pendingChooser;
    private boolean closed;

    /**
     * Creates a new {@code McpFileGrantDomain} instance.
     *
     * @param files the files
     * @param execution the execution
     */
    public McpFileGrantDomain(UserFileAccessService files, McpExecutionBridge execution) {
        this(files, execution, Clock.systemUTC(), event -> {});
    }

    /**
     * Creates a new {@code McpFileGrantDomain} instance.
     *
     * @param files the files
     * @param execution the execution
     * @param clock the clock
     */
    public McpFileGrantDomain(UserFileAccessService files, McpExecutionBridge execution, Clock clock) {
        this(files, execution, clock, event -> {});
    }

    /**
     * Creates a new {@code McpFileGrantDomain} instance.
     *
     * @param files the files
     * @param execution the execution
     * @param jobObserver the job observer
     */
    public McpFileGrantDomain(
            UserFileAccessService files, McpExecutionBridge execution, Consumer<McpJobEvent> jobObserver) {
        this(files, execution, Clock.systemUTC(), jobObserver);
    }

    /**
     * Creates a new {@code McpFileGrantDomain} instance.
     *
     * @param files the files
     * @param execution the execution
     * @param clock the clock
     * @param jobObserver the job observer
     */
    public McpFileGrantDomain(
            UserFileAccessService files, McpExecutionBridge execution, Clock clock, Consumer<McpJobEvent> jobObserver) {
        this.files = Objects.requireNonNull(files);
        this.execution = Objects.requireNonNull(execution);
        this.clock = Objects.requireNonNull(clock);
        this.jobObserver = Objects.requireNonNull(jobObserver);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final String capabilityId = "cubism.editor-ui.file-commands";
        final List<String> versions = McpVersionMatrix.capability(capabilityId);
        var tools = new ArrayList<McpRegisteredTool>();
        for (String name : List.of(REQUEST, STATUS, REVOKE)) {
            final boolean isRead = name.equals(STATUS);
            final McpOperationEffect effect =
                    isRead ? McpOperationEffect.READ : McpOperationEffect.EXTERNAL_SIDE_EFFECT;
            final String operation =
                    name.equals(REQUEST) ? "request_grant" : (isRead ? "grant_status" : "revoke_grant");
            tools.add(McpRegisteredTool.typed(
                    McpFileGrantSchemas.definition(name),
                    effect,
                    McpExecutionAffinity.DIRECT,
                    isRead,
                    McpVersionSupport.exact(
                            capabilityId,
                            versions,
                            List.of(McpVersionSupport.OperationSupport.available(
                                    operation,
                                    effect,
                                    isRead,
                                    McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                    versions,
                                    "Session-scoped user file access grant operation " + operation))),
                    execution,
                    args -> call(name, args)));
        }
        return McpToolCatalog.of(tools);
    }

    private Map<String, Object> call(String name, Map<String, Object> args) {
        try {
            String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) return error("SESSION_REQUIRED");
            String operation = text(args.get("operationId"), 128);
            if (name.equals(REQUEST)) return request(new Key(session, operation), args);
            final int awaitTimeoutMs = name.equals(STATUS) ? McpJobAwait.parseTimeoutMs(args) : 0;
            final Key key = new Key(session, operation);
            Entry entry;
            synchronized (this) {
                expire();
                if (closed) return error("UNAVAILABLE");
                entry = requests.get(key);
                if (entry == null) return error("NOT_FOUND");
                if (name.equals(REVOKE)) {
                    retire(entry, "REVOKED");
                    return output(entry);
                }
                if (awaitTimeoutMs <= 0 || entry.completed.isDone()) {
                    return output(entry);
                }
            }
            McpJobAwait.await(entry.completed, awaitTimeoutMs);
            synchronized (this) {
                expire();
                if (closed) return error("UNAVAILABLE");
                final Entry current = requests.get(key);
                return current == null ? error("NOT_FOUND") : output(current);
            }
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (IllegalArgumentException failure) {
            return error("INVALID_ARGUMENT");
        } catch (RuntimeException failure) {
            return error("UNAVAILABLE");
        }
    }

    private Map<String, Object> request(Key key, Map<String, Object> args) {
        String purpose = text(args.get("purpose"), 200);
        var mode = UserFileMode.valueOf(text(args.get("mode"), 5));
        boolean bundleScoped = false;
        Object rawBundle = args.get("bundleScoped");
        if (rawBundle != null) {
            if (!(rawBundle instanceof Boolean flag)) throw new IllegalArgumentException();
            bundleScoped = flag;
        }
        if (bundleScoped && mode != UserFileMode.WRITE) {
            throw new IllegalArgumentException();
        }
        if (!(args.get("allowedExtensions") instanceof List<?> raw) || raw.isEmpty() || raw.size() > 8)
            throw new IllegalArgumentException();
        var extensions = new ArrayList<String>();
        for (Object extension : raw) extensions.add(text(extension, 32));
        // SDK validates extension syntax too; do it before reserving an operation or opening UI.
        var request = new UserFileRequest(
                UUID.randomUUID().toString(),
                "MCP file access (" + mode + (bundleScoped ? ", bundle" : "") + "): " + purpose,
                extensions,
                mode,
                UserFileLifetime.UNTIL_DISABLE);
        String fingerprint = McpWriteResults.digest(args);
        Entry entry;
        synchronized (this) {
            expire();
            if (closed) return error("UNAVAILABLE");
            var existing = requests.get(key);
            if (existing != null)
                return existing.fingerprint.equals(fingerprint) ? output(existing) : error("OPERATION_ID_CONFLICT");
            if (!files.isAvailable()) return error("UNAVAILABLE");
            if (pendingChooser != null) return error("CHOOSER_BUSY");
            if (McpWriteResults.sessionEntryCount(requests, Key::session, key.session) >= MAX_REQUESTS)
                return error("RESULT_STORE_FULL");
            entry = new Entry(
                    key, fingerprint, mode, bundleScoped, clock.instant().plus(TTL), extensions);
            requests.put(key, entry);
            pendingChooser = entry;
        }
        synchronized (this) {
            // Order chooser admission against revoke/session close. Never cancel its native stage.
            if (closed || !"PENDING".equals(entry.state) || requests.get(key) != entry) {
                if (pendingChooser == entry) pendingChooser = null;
                return output(entry);
            }
            try {
                CompletionStage<UserFileRequestResult> stage =
                        entry.bundleScoped ? files.requestBundleWrite(request) : files.request(request);
                Objects.requireNonNull(stage).whenComplete((result, failure) -> complete(entry, result, failure));
            } catch (RuntimeException failure) {
                complete(entry, null, failure);
            }
            expire();
            return output(entry);
        }
    }

    /** Transfers a grant exactly once at the host-admission boundary. The caller must close it.
     * @param grantId grant id
     * @param ordinal ordinal
     * @return result of read psd
     * Expiry/revocation cannot undo an already admitted native command; the lease owns cleanup. */
    public dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot readPsd(String grantId, int ordinal) {
        try (var lease = consume(
                McpRequestRegistry.currentSessionId(),
                grantId,
                UserFileMode.READ,
                dev.turboism.plugin.psd.PsdSources.EXTENSION)) {
            return dev.turboism.plugin.psd.PsdSources.read(files, lease.handle(), ordinal);
        }
    }

    /**
     * Handles consume.
     *
     * @param session session
     * @param grantId grant id
     * @param mode mode
     * @return result of consume
     */
    public synchronized Lease consume(String session, String grantId, UserFileMode mode) {
        return consume(session, grantId, mode, (Set<String>) null);
    }

    /**
     * Handles consume.
     *
     * @param session session
     * @param grantId grant id
     * @param mode mode
     * @param requiredExtension required extension
     * @return result of consume
     */
    public synchronized Lease consume(String session, String grantId, UserFileMode mode, String requiredExtension) {
        return consume(session, grantId, mode, requiredExtension == null ? null : Set.of(requiredExtension));
    }

    /**
     * Handles consume.
     *
     * @param session session
     * @param grantId grant id
     * @param mode mode
     * @param allowedSingleExtensions allowed single extensions
     * @return result of consume
     */
    public synchronized Lease consume(
            String session, String grantId, UserFileMode mode, Set<String> allowedSingleExtensions) {
        return consume(session, grantId, mode, allowedSingleExtensions, false);
    }

    /**
     * Handles consume.
     *
     * @param session session
     * @param grantId grant id
     * @param mode mode
     * @param allowedSingleExtensions allowed single extensions
     * @param requireBundleScoped require bundle scoped
     * @return result of consume
     */
    public synchronized Lease consume(
            String session,
            String grantId,
            UserFileMode mode,
            Set<String> allowedSingleExtensions,
            boolean requireBundleScoped) {
        expire();
        if (closed || session.isBlank()) throw new IllegalStateException("GRANT_UNAVAILABLE");
        for (Entry entry : requests.values()) {
            if (!entry.key.session.equals(session) || !Objects.equals(entry.grantId, grantId)) continue;
            if (!"GRANTED".equals(entry.state) || entry.handle == null)
                throw new IllegalStateException("GRANT_UNAVAILABLE");
            if (entry.mode != mode) throw new IllegalArgumentException("GRANT_MODE_MISMATCH");
            if (entry.bundleScoped != requireBundleScoped || entry.handle.isBundleGrant() != requireBundleScoped) {
                throw new IllegalArgumentException("GRANT_SCOPE_MISMATCH");
            }
            if (allowedSingleExtensions != null
                    && (entry.extensions.size() != 1
                            || !allowedSingleExtensions.contains(
                                    entry.extensions.iterator().next())))
                throw new IllegalArgumentException("GRANT_EXTENSION_MISMATCH");
            var handle = entry.handle;
            entry.handle = null;
            entry.state = "CONSUMED";
            return new Lease(handle);
        }
        throw new IllegalStateException("GRANT_UNAVAILABLE");
    }

    /**
     * Consumes a single-file grant whose authorized extensions are a non-empty subset of {@code allowedExtensions}.
     *
     * @param session the session
     * @param grantId the grant id
     * @param mode the mode
     * @param allowedExtensions the allowed extensions
     * @return the result
     */
    public synchronized Lease consumeAllowedExtensions(
            String session, String grantId, UserFileMode mode, Set<String> allowedExtensions) {
        expire();
        if (closed || session.isBlank()) throw new IllegalStateException("GRANT_UNAVAILABLE");
        for (Entry entry : requests.values()) {
            if (!entry.key.session.equals(session) || !Objects.equals(entry.grantId, grantId)) continue;
            if (!"GRANTED".equals(entry.state) || entry.handle == null)
                throw new IllegalStateException("GRANT_UNAVAILABLE");
            if (entry.mode != mode) throw new IllegalArgumentException("GRANT_MODE_MISMATCH");
            if (entry.bundleScoped || entry.handle.isBundleGrant()) {
                throw new IllegalArgumentException("GRANT_SCOPE_MISMATCH");
            }
            if (allowedExtensions != null
                    && (entry.extensions.isEmpty() || !allowedExtensions.containsAll(entry.extensions))) {
                throw new IllegalArgumentException("GRANT_EXTENSION_MISMATCH");
            }
            var handle = entry.handle;
            entry.handle = null;
            entry.state = "CONSUMED";
            return new Lease(handle);
        }
        throw new IllegalStateException("GRANT_UNAVAILABLE");
    }

    /** Cross-package type {@code Lease}. */
    public static final class Lease implements AutoCloseable {
        private UserFileHandle handle;

        /**
         * Creates a new {@code Lease} instance.
         *
         * @param handle the handle
         */
        public Lease(UserFileHandle handle) {
            this.handle = handle;
        }

        /**
         * Handles handle.
         *
         * @return the result
         */
        public UserFileHandle handle() {
            if (handle == null) throw new IllegalStateException("GRANT_UNAVAILABLE");
            return handle;
        }

        @Override
        public void close() {
            var value = handle;
            handle = null;
            release(value);
        }
    }

    private void complete(Entry entry, UserFileRequestResult result, Throwable failure) {
        McpJobEvent event = null;
        synchronized (this) {
            if (pendingChooser == entry) pendingChooser = null;
            UserFileHandle handle = result == null ? null : result.handle().orElse(null);
            expire();
            if (closed || !"PENDING".equals(entry.state) || requests.get(entry.key) != entry) {
                release(handle);
                entry.completed.complete(null);
                return;
            }
            if (failure != null || result == null) {
                release(handle);
                entry.state = "FAILED";
            } else if (result.status() != UserFileRequestStatus.GRANTED) {
                entry.state = result.status().name();
            } else {
                try {
                    if (handle.mode() != entry.mode
                            || handle.isBundleGrant() != entry.bundleScoped
                            || handle.lifetime() != UserFileLifetime.UNTIL_DISABLE
                            || handle.state() != UserFileHandleState.ACTIVE) {
                        release(handle);
                        entry.state = "FAILED";
                    } else {
                        entry.handle = handle;
                        entry.grantId = UUID.randomUUID().toString();
                        entry.state = "GRANTED";
                    }
                } catch (RuntimeException unavailable) {
                    release(handle);
                    entry.state = "FAILED";
                }
            }
            entry.completed.complete(null);
            final boolean ok = "GRANTED".equals(entry.state);
            event = new McpJobEvent(
                    entry.key.session, "files.grant", entry.key.operation, entry.state, ok ? "" : entry.state, ok);
        }
        emitJobEvent(event);
    }

    private void emitJobEvent(McpJobEvent event) {
        if (event == null) return;
        try {
            jobObserver.accept(event);
        } catch (RuntimeException ignored) {
            // Never let notification listeners disrupt file grant completion.
        }
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public synchronized void dropSession(String session) {
        requests.entrySet().removeIf(item -> {
            if (!item.getKey().session.equals(session)) return false;
            retire(item.getValue(), "SESSION_CLOSED");
            return true;
        });
    }

    /** Executes expire. */
    public synchronized void expire() {
        var now = clock.instant();
        for (Entry entry : requests.values()) {
            if (!now.isBefore(entry.expiresAt)) retire(entry, "EXPIRED");
            if (entry.handle != null) {
                try {
                    var state = entry.handle.state();
                    if (state != UserFileHandleState.ACTIVE) retire(entry, state.name());
                } catch (RuntimeException unavailable) {
                    retire(entry, "FAILED");
                }
            }
        }
    }

    private void retire(Entry entry, String state) {
        if (!Set.of("PENDING", "GRANTED").contains(entry.state)) return;
        entry.state = state;
        entry.completed.complete(null);
        var handle = entry.handle;
        entry.handle = null;
        release(handle);
    }

    private static void release(UserFileHandle handle) {
        if (handle == null) return;
        try {
            handle.revoke();
        } catch (RuntimeException ignored) {
            // Still attempt independent close; never leak native exception text or a path.
        }
        try {
            handle.close();
        } catch (RuntimeException ignored) {
            // MCP capability has already been removed even if native cleanup fails.
        }
    }

    private Map<String, Object> output(Entry entry) {
        var data = new LinkedHashMap<String, Object>();
        data.put("ok", true);
        data.put("operationId", entry.key.operation);
        data.put("state", entry.state);
        data.put("mode", entry.mode.name());
        data.put("bundleScoped", entry.bundleScoped);
        data.put("expiresAt", entry.expiresAt.toString());
        data.put("grantId", "GRANTED".equals(entry.state) ? entry.grantId : null);
        data.put("nativeChooserPending", pendingChooser == entry);
        data.put("hostCancellationConfirmed", false);
        return McpWriteResults.envelope(data);
    }

    private static Map<String, Object> error(String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    private static String text(Object value, int max) {
        if (!(value instanceof String text)
                || text.isBlank()
                || text.length() > max
                || text.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        return text;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        for (Entry entry : requests.values()) retire(entry, "SERVER_CLOSED");
        requests.clear();
        // pendingChooser remains referenced until native completion, which must dispose a late grant.
    }

    private record Key(String session, String operation) {}

    private static final class Entry {
        final Key key;
        final String fingerprint;
        final UserFileMode mode;
        final boolean bundleScoped;
        final Instant expiresAt;
        final Set<String> extensions;
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        String state = "PENDING";
        String grantId;
        public UserFileHandle handle;

        Entry(
                Key key,
                String fingerprint,
                UserFileMode mode,
                boolean bundleScoped,
                Instant expiresAt,
                List<String> extensions) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.mode = mode;
            this.bundleScoped = bundleScoped;
            this.expiresAt = expiresAt;
            this.extensions = extensions.stream()
                    .map(value -> value.toLowerCase(Locale.ROOT))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }
}
