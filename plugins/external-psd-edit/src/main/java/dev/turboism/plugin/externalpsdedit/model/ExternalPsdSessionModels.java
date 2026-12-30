package dev.turboism.plugin.externalpsdedit.model;

import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.TaskHandle;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Session state, anchor keys, and target resolution records for external PSD editing. */
public final class ExternalPsdSessionModels {

    private ExternalPsdSessionModels() {}

    /** Lifecycle state of an external PSD edit session. */
    public enum State {
        /** Exporting the initial PSD file from the Cubism model. */
        EXPORTING,
        /** Launching the external image editor for the exported PSD file. */
        OPENING,
        /** Actively watching the exported PSD file for saves. */
        ACTIVE,
        /** Temporarily paused while the target relation cannot be resolved unambiguously. */
        PAUSED,
        /** Permanently stopped and cleaned up. */
        STOPPED
    }

    /** Tracks an in-flight PSD revision reload task and its native dispatch state. */
    public static final class RevisionTask {
        private final PsdFileRevision revision;
        private TaskHandle handle;
        private boolean nativeDispatched;
        private boolean terminal;

        /**
         * Creates a revision task for the given PSD file revision.
         *
         * @param revision detected PSD file revision
         */
        public RevisionTask(final PsdFileRevision revision) {
            this.revision = Objects.requireNonNull(revision, "revision");
        }

        /**
         * Marks the task as dispatched to the native host unless already terminal.
         *
         * @return {@code true} if native dispatch may proceed
         */
        public synchronized boolean beginNativeDispatch() {
            if (terminal) {
                return false;
            }
            nativeDispatched = true;
            return true;
        }

        /**
         * Transitions the task to its terminal state.
         *
         * @return {@code true} if the task became terminal before native dispatch
         */
        public synchronized boolean markTerminal() {
            if (terminal) {
                return false;
            }
            terminal = true;
            return !nativeDispatched;
        }

        /**
         * Attaches the scheduled task handle.
         *
         * @param value scheduled task handle
         * @return {@code true} if the task was already terminal when the handle was attached
         */
        public synchronized boolean attachHandle(final TaskHandle value) {
            handle = Objects.requireNonNull(value, "handle");
            return terminal;
        }

        /**
         * Reports whether native dispatch has begun.
         *
         * @return {@code true} if dispatched to the native host
         */
        public synchronized boolean nativeDispatched() {
            return nativeDispatched;
        }

        /**
         * Returns the PSD file revision associated with this task.
         *
         * @return PSD file revision
         */
        public PsdFileRevision revision() {
            return revision;
        }

        /**
         * Returns the attached task handle, if any.
         *
         * @return attached task handle or {@code null}
         */
        public synchronized TaskHandle handle() {
            return handle;
        }
    }

    /**
     * Immutable anchor identifying an external PSD edit session within a document binding and generation.
     *
     * @param binding document binding identifier
     * @param modelId target Cubism model identifier
     * @param generation document generation counter
     * @param modelImageIds non-empty set of model image identifiers anchored to this session
     */
    public record SessionKey(String binding, ModelId modelId, long generation, Set<ModelImageId> modelImageIds) {
        /**
         * Validates non-null fields and defensively copies {@code modelImageIds}.
         *
         * @param binding document binding identifier
         * @param modelId target Cubism model identifier
         * @param generation document generation counter
         * @param modelImageIds non-empty set of model image identifiers
         */
        public SessionKey {
            binding = Objects.requireNonNull(binding, "binding");
            modelId = Objects.requireNonNull(modelId, "modelId");
            modelImageIds = Set.copyOf(Objects.requireNonNull(modelImageIds, "modelImageIds"));
            if (modelImageIds.isEmpty()) {
                throw new IllegalArgumentException("modelImageIds must not be empty");
            }
        }
    }

    /**
     * Initial target seed pairing a session key with its starting raw image identifier.
     *
     * @param key anchored session key
     * @param rawImageId initial raw image identifier
     */
    public record TargetSeed(SessionKey key, RawImageId rawImageId) {
        /**
         * Validates non-null target seed components.
         *
         * @param key anchored session key
         * @param rawImageId initial raw image identifier
         */
        public TargetSeed {
            key = Objects.requireNonNull(key, "key");
            rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
        }
    }

    /**
     * Resolved live target for applying a PSD reload.
     *
     * @param model active Cubism model
     * @param relations current texture source relations snapshot
     * @param rawImageId resolved raw image identifier
     */
    public record ResolvedTarget(CubismModel model, TextureSourcesSnapshot relations, RawImageId rawImageId) {}

    /**
     * Outcome of resolving an external edit session target against the current host state.
     *
     * @param target resolved target when available
     * @param reason diagnostic reason when unavailable
     */
    public record TargetResolution(Optional<ResolvedTarget> target, String reason) {
        /**
         * Validates non-null resolution components.
         *
         * @param target resolved target when available
         * @param reason diagnostic reason when unavailable
         */
        public TargetResolution {
            target = Objects.requireNonNull(target, "target");
            reason = Objects.requireNonNull(reason, "reason");
        }

        /**
         * Creates an available target resolution.
         *
         * @param target resolved target
         * @return available target resolution
         */
        public static TargetResolution available(final ResolvedTarget target) {
            return new TargetResolution(Optional.of(target), "");
        }

        /**
         * Creates an unavailable target resolution with a diagnostic reason.
         *
         * @param reason explanation of why the target is unavailable
         * @return unavailable target resolution
         */
        public static TargetResolution unavailable(final String reason) {
            return new TargetResolution(Optional.empty(), reason);
        }
    }

    /** Mutable state container for a single external PSD edit session. */
    public static final class Session {
        /** Immutable session key. */
        public final SessionKey key;
        /** Most recently observed raw image identifier for this session. */
        public RawImageId currentRawImageId;
        /** Current session lifecycle state. */
        public volatile State state = State.EXPORTING;
        /** Runtime-managed temporary PSD edit file handle. */
        public volatile PsdEditFile file;
        /** Save watcher registration handle. */
        public volatile Registration saveRegistration;
        /** Revision currently being reloaded, or {@code null}. */
        public PsdFileRevision inFlightRevision;
        /** Task tracking the currently in-flight reload, or {@code null}. */
        public RevisionTask inFlightTask;
        /** Latest coalesced save revision waiting to run after the in-flight reload. */
        public PsdFileRevision pendingRevision;
        /** Last revision successfully consumed by the host. */
        public PsdFileRevision lastConsumedRevision;
        /** Last observed texture relation revision counter. */
        public long observedRelationRevision = -1L;
        /** Monotonic state transition counter guarding concurrent updates. */
        public long transitionVersion;

        /**
         * Creates a new session in the {@link State#EXPORTING} state from the given seed.
         *
         * @param target initial target seed
         */
        public Session(final TargetSeed target) {
            this.key = target.key();
            this.currentRawImageId = target.rawImageId();
        }

        /**
         * Reports whether the session has not been stopped.
         *
         * @return {@code true} if live
         */
        public synchronized boolean isLive() {
            return state != State.STOPPED;
        }

        /**
         * Reports whether an existing exported PSD file can be reopened in the external editor.
         *
         * @return {@code true} if reopenable
         */
        public synchronized boolean isReopenable() {
            return (state == State.ACTIVE || state == State.PAUSED) && file != null;
        }

        /**
         * Reports whether incoming file-save notifications should be processed.
         *
         * @return {@code true} if saves are accepted
         */
        public synchronized boolean acceptsSaves() {
            return (state == State.ACTIVE || state == State.OPENING) && file != null;
        }

        /**
         * Reports whether this session participates in relation-refresh reconciliation.
         *
         * @return {@code true} if active
         */
        public synchronized boolean isRefreshCandidate() {
            return state == State.ACTIVE;
        }

        /**
         * Reports whether a native reload is currently in flight.
         *
         * @return {@code true} if an in-flight revision exists
         */
        public synchronized boolean hasNativeInFlight() {
            return inFlightRevision != null;
        }

        /**
         * Returns the current monotonic transition version.
         *
         * @return transition version
         */
        public synchronized long transitionVersion() {
            return transitionVersion;
        }

        /**
         * Checks whether the session is still at {@code expectedVersion}.
         *
         * @param expectedVersion expected transition version
         * @return {@code true} if unchanged
         */
        public synchronized boolean isAtTransition(final long expectedVersion) {
            return transitionVersion == expectedVersion;
        }

        /**
         * Updates the tracked raw image identifier if the session is still eligible and at {@code expectedVersion}.
         *
         * @param raw newly observed raw image identifier
         * @param relationRevision observed texture relation revision
         * @param expectedVersion expected transition version
         * @return {@code true} if the observation was recorded
         */
        public synchronized boolean recordObservedRaw(
                final RawImageId raw, final long relationRevision, final long expectedVersion) {
            if (state == State.STOPPED
                    || state == State.PAUSED
                    || inFlightRevision != null
                    || transitionVersion != expectedVersion) {
                return false;
            }
            currentRawImageId = Objects.requireNonNull(raw, "raw");
            observedRelationRevision = relationRevision;
            transitionVersion++;
            return true;
        }

        /**
         * Reports whether {@code revision} matches the currently in-flight revision.
         *
         * @param revision candidate revision
         * @return {@code true} if in flight
         */
        public synchronized boolean isInFlight(final PsdFileRevision revision) {
            return Objects.equals(inFlightRevision, revision);
        }

        /**
         * Reports whether {@code revision} was already consumed.
         *
         * @param revision candidate revision
         * @return {@code true} if already consumed
         */
        public synchronized boolean isConsumed(final PsdFileRevision revision) {
            return Objects.equals(lastConsumedRevision, revision);
        }

        /**
         * Returns the currently tracked raw image identifier.
         *
         * @return current raw image identifier
         */
        public synchronized RawImageId rawImageId() {
            return currentRawImageId;
        }

        /**
         * Checks whether this session belongs to the specified document binding, model, and generation.
         *
         * @param binding document binding identifier
         * @param modelId model identifier
         * @param generation document generation
         * @return {@code true} if all three match
         */
        public boolean matchesContext(final String binding, final ModelId modelId, final long generation) {
            return key.binding().equals(binding) && key.modelId().equals(modelId) && key.generation() == generation;
        }

        /**
         * Checks whether this session belongs to the specified document binding and generation.
         *
         * @param binding document binding identifier
         * @param generation document generation
         * @return {@code true} if binding and generation match
         */
        public boolean matchesRelationContext(final String binding, final long generation) {
            return key.binding().equals(binding) && key.generation() == generation;
        }

        /**
         * Returns the PSD edit file handle if the session is currently reopenable, or {@code null}.
         *
         * @return reopenable PSD edit file or {@code null}
         */
        public synchronized PsdEditFile reopenableFile() {
            return isReopenable() ? file : null;
        }

        /** Transitions the session to {@link State#STOPPED} and releases its watcher, file, and task handles. */
        public void stop() {
            final RevisionTask task;
            final Registration registration;
            final PsdEditFile editFile;
            synchronized (this) {
                if (state == State.STOPPED) {
                    return;
                }
                state = State.STOPPED;
                transitionVersion++;
                inFlightRevision = null;
                task = inFlightTask;
                inFlightTask = null;
                pendingRevision = null;
                registration = saveRegistration;
                saveRegistration = null;
                editFile = file;
                file = null;
            }
            closeRegistrationQuietly(registration);
            stopFileQuietly(editFile);
            if (task != null) {
                closeTaskHandle(task.handle());
            }
        }
    }

    /**
     * Stops a PSD edit file handle, ignoring runtime exceptions during teardown.
     *
     * @param file PSD edit file handle, or {@code null}
     */
    public static void stopFileQuietly(final PsdEditFile file) {
        if (file == null) {
            return;
        }
        try {
            file.stop();
        } catch (RuntimeException ignored) {
            // best effort: the session is already gone
        }
    }

    /**
     * Closes a registration handle, ignoring runtime exceptions during teardown.
     *
     * @param registration registration handle, or {@code null}
     */
    public static void closeRegistrationQuietly(final Registration registration) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (RuntimeException ignored) {
            // A failed startup path must not retain a save callback.
        }
    }

    /**
     * Closes a scheduled task handle, ignoring runtime exceptions during teardown.
     *
     * @param handle task handle, or {@code null}
     */
    public static void closeTaskHandle(final TaskHandle handle) {
        if (handle == null) {
            return;
        }
        try {
            handle.close();
        } catch (RuntimeException ignored) {
            // A terminal task handle is already outside the plugin's work boundary.
        }
    }
}
