package dev.turboism.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.runtime.json.RuntimeJsonFields;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Atomic persistence for the automatic-check attempt and validated cached result. */
public final class UpdateStateStore {
    /** Schema version. */
    public static final int SCHEMA_VERSION = 1;
    /** File name. */
    public static final String FILE_NAME = "update-state.json";

    private final Path home;
    private final Path path;
    private final Object lock;
    private final Consumer<String> diagnostic;
    private final UpdateDiscoveryParser parser;

    /**
     * Creates a new {@code UpdateStateStore} instance.
     *
     * @param home the home
     */
    public UpdateStateStore(final Path home) {
        this(home, UpdateDiscovery.CHANNEL_STABLE, ignored -> {});
    }

    /**
     * Creates a new {@code UpdateStateStore} instance.
     *
     * @param home the home
     * @param diagnostic the diagnostic
     */
    public UpdateStateStore(final Path home, final Consumer<String> diagnostic) {
        this(home, UpdateDiscovery.CHANNEL_STABLE, diagnostic);
    }

    /**
     * Creates an update-state store bound to the expected release channel.
     *
     * @param home the home
     * @param expectedChannel the expected channel
     * @param diagnostic the diagnostic
     */
    public UpdateStateStore(final Path home, final String expectedChannel, final Consumer<String> diagnostic) {
        this.home = UpdateFileSupport.normalizeHome(home);
        this.path = this.home.resolve(FILE_NAME).normalize();
        if (!path.startsWith(this.home)) throw new IllegalArgumentException("state path escaped home");
        this.lock = UpdateFileSupport.lockFor(path);
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.parser = new UpdateDiscoveryParser(expectedChannel);
    }

    /**
     * Returns the isolated update-state file path.
     *
     * @return the path
     */
    public Path path() {
        return path;
    }

    /**
     * Reads cached state, recovering to an empty state when invalid or absent.
     *
     * @return the read
     */
    public State read() {
        synchronized (lock) {
            try {
                final ObjectNode root = UpdateFileSupport.readObject(home, path);
                if (root == null) return State.empty();
                return parse(root);
            } catch (RuntimeException | IOException failure) {
                UpdateFileSupport.report(diagnostic, "UPDATE_STATE_CORRUPT");
                return State.empty();
            }
        }
    }

    /** Decodes one document; throws unless it is the current schema this build understands. */
    private State parse(final ObjectNode root) throws IOException {
        final JsonNode schema = root.get("schemaVersion");
        if (schema == null
                || !schema.isIntegralNumber()
                || !schema.canConvertToInt()
                || schema.intValue() != SCHEMA_VERSION) {
            throw new IOException("state schema invalid");
        }
        final Optional<Instant> attempt = optionalInstant(root.get("lastAutomaticAttempt"));
        final Optional<String> etag = optionalEtag(root.get("etag"));
        final JsonNode cached = root.get("cachedResult");
        if (cached != null && !cached.isNull() && cachedChannelDiffers(cached)) {
            // A channel switch invalidates the previous channel's cache; that is not corruption.
            return new State(attempt, Optional.empty(), Optional.empty());
        }
        final Optional<UpdateDiscovery> cachedResult =
                cached == null || cached.isNull() ? Optional.empty() : Optional.of(parser.parseNode(cached));
        return new State(attempt, cachedResult, etag);
    }

    /** True when a persisted discovery document belongs to another release channel. */
    private boolean cachedChannelDiffers(final JsonNode cached) {
        final JsonNode channel = cached.get("channel");
        return channel != null
                && channel.isTextual()
                && !parser.expectedChannel().equals(channel.textValue());
    }

    /**
     * Keeps one image of a document this build can no longer read before the new state replaces it.
     *
     * <p>{@link #read} deliberately degrades a corrupt or future document to an empty state without
     * touching it. The next save is the destructive step: without this image an identification
     * check from a newer build would be silently replaced by an empty state and nobody could tell
     * what had been there.</p>
     */
    private void preserveUnreadableState() {
        try {
            final ObjectNode root = UpdateFileSupport.readObject(home, path);
            if (root == null) return;
            parse(root);
        } catch (IOException | RuntimeException unreadable) {
            UpdateFileSupport.preserveUnreadable(home, path);
        }
    }

    /**
     * Atomically saves the automatic-check attempt and validated cache.
     *
     * @param state the state
     * @return the save
     */
    public SaveResult save(final State state) {
        Objects.requireNonNull(state, "state");
        synchronized (lock) {
            final ObjectNode root = UpdateFileSupport.JSON.createObjectNode();
            root.put("schemaVersion", SCHEMA_VERSION);
            state.lastAutomaticAttempt().ifPresent(value -> root.put("lastAutomaticAttempt", value.toString()));
            state.etag().ifPresent(value -> root.put("etag", value));
            state.cachedResult().ifPresent(value -> root.set("cachedResult", value.toJson(UpdateFileSupport.JSON)));
            try {
                // Revalidate the complete detached candidate before persistence; never merge capability
                // or identity fields from a different response or an earlier cache entry.
                state.cachedResult().ifPresent(value -> parser.parseNode(value.toJson(UpdateFileSupport.JSON)));
                preserveUnreadableState();
                UpdateFileSupport.writeAtomic(home, path, root);
                return SaveResult.success();
            } catch (RuntimeException | IOException failure) {
                UpdateFileSupport.report(diagnostic, "UPDATE_STATE_WRITE_FAILED");
                return SaveResult.failed("Automatic update state could not be saved.");
            }
        }
    }

    private static Optional<Instant> optionalInstant(final JsonNode value) throws IOException {
        return RuntimeJsonFields.optionalInstant(
                value,
                false,
                ignored -> new IOException("invalid state timestamp"),
                (ignored, cause) -> new IOException("invalid state timestamp", cause));
    }

    private static Optional<String> optionalEtag(final JsonNode value) throws IOException {
        return RuntimeJsonFields.optionalEtag(value, 512, ignored -> new IOException("invalid state etag"));
    }

    /**
     * Immutable persisted automatic-check state and validated cache.
     *
     * @param lastAutomaticAttempt the last automatic attempt
     * @param cachedResult the cached result
     * @param etag the etag
     */
    public record State(
            Optional<Instant> lastAutomaticAttempt, Optional<UpdateDiscovery> cachedResult, Optional<String> etag) {
        /**
         * Validates the persisted state components.
         *
         * @param lastAutomaticAttempt the last automatic attempt
         * @param cachedResult the cached result
         * @param etag the etag
         */
        public State {
            lastAutomaticAttempt = Objects.requireNonNull(lastAutomaticAttempt, "lastAutomaticAttempt");
            cachedResult = Objects.requireNonNull(cachedResult, "cachedResult");
            etag = Objects.requireNonNull(etag, "etag");
            if (etag.isPresent()
                    && (etag.orElseThrow().isBlank()
                            || etag.orElseThrow().length() > 512
                            || etag.orElseThrow().indexOf('\r') >= 0
                            || etag.orElseThrow().indexOf('\n') >= 0)) {
                throw new IllegalArgumentException("etag is invalid");
            }
        }

        /**
         * Returns a state with no prior attempt, cache, or validator.
         *
         * @return the empty
         */
        public static State empty() {
            return new State(Optional.empty(), Optional.empty(), Optional.empty());
        }
    }

    /**
     * Result of persisting automatic-update state.
     *
     * @param saved whether saved is enabled
     * @param message the message
     */
    public record SaveResult(boolean saved, String message) {
        /**
         * Creates a new {@code SaveResult} instance.
         *
         * @param saved whether saved is enabled
         * @param message the message
         */
        public SaveResult {
            message = Objects.requireNonNull(message, "message");
        }

        static SaveResult success() {
            return new SaveResult(true, "Update state saved.");
        }

        static SaveResult failed(final String message) {
            return new SaveResult(false, message);
        }
    }
}
