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

    public enum State {
        EXPORTING,
        OPENING,
        ACTIVE,
        PAUSED,
        STOPPED
    }

    public static final class RevisionTask {
        private final PsdFileRevision revision;
        private TaskHandle handle;
        private boolean nativeDispatched;
        private boolean terminal;

        public RevisionTask(final PsdFileRevision revision) {
            this.revision = Objects.requireNonNull(revision, "revision");
        }

        public synchronized boolean beginNativeDispatch() {
            if (terminal) {
                return false;
            }
            nativeDispatched = true;
            return true;
        }

        public synchronized boolean markTerminal() {
            if (terminal) {
                return false;
            }
            terminal = true;
            return !nativeDispatched;
        }

        public synchronized boolean attachHandle(final TaskHandle value) {
            handle = Objects.requireNonNull(value, "handle");
            return terminal;
        }

        public synchronized boolean nativeDispatched() {
            return nativeDispatched;
        }

        public PsdFileRevision revision() {
            return revision;
        }

        public synchronized TaskHandle handle() {
            return handle;
        }
    }

    public record SessionKey(String binding, ModelId modelId, long generation, Set<ModelImageId> modelImageIds) {
        public SessionKey {
            binding = Objects.requireNonNull(binding, "binding");
            modelId = Objects.requireNonNull(modelId, "modelId");
            modelImageIds = Set.copyOf(Objects.requireNonNull(modelImageIds, "modelImageIds"));
            if (modelImageIds.isEmpty()) {
                throw new IllegalArgumentException("modelImageIds must not be empty");
            }
        }
    }

    public record TargetSeed(SessionKey key, RawImageId rawImageId) {
        public TargetSeed {
            key = Objects.requireNonNull(key, "key");
            rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
        }
    }

    public record ResolvedTarget(CubismModel model, TextureSourcesSnapshot relations, RawImageId rawImageId) {}

    public record TargetResolution(Optional<ResolvedTarget> target, String reason) {
        public TargetResolution {
            target = Objects.requireNonNull(target, "target");
            reason = Objects.requireNonNull(reason, "reason");
        }

        public static TargetResolution available(final ResolvedTarget target) {
            return new TargetResolution(Optional.of(target), "");
        }

        public static TargetResolution unavailable(final String reason) {
            return new TargetResolution(Optional.empty(), reason);
        }
    }

    public static final class Session {
        public final SessionKey key;
        public RawImageId currentRawImageId;
        public volatile State state = State.EXPORTING;
        public volatile PsdEditFile file;
        public volatile Registration saveRegistration;
        public PsdFileRevision inFlightRevision;
        public RevisionTask inFlightTask;
        public PsdFileRevision pendingRevision;
        public PsdFileRevision lastConsumedRevision;
        public long observedRelationRevision = -1L;
        public long transitionVersion;

        public Session(final TargetSeed target) {
            this.key = target.key();
            this.currentRawImageId = target.rawImageId();
        }

        public synchronized boolean isLive() {
            return state != State.STOPPED;
        }

        public synchronized boolean isReopenable() {
            return (state == State.ACTIVE || state == State.PAUSED) && file != null;
        }

        public synchronized boolean acceptsSaves() {
            return (state == State.ACTIVE || state == State.OPENING) && file != null;
        }

        public synchronized boolean isRefreshCandidate() {
            return state == State.ACTIVE;
        }

        public synchronized boolean hasNativeInFlight() {
            return inFlightRevision != null;
        }

        public synchronized long transitionVersion() {
            return transitionVersion;
        }

        public synchronized boolean isAtTransition(final long expectedVersion) {
            return transitionVersion == expectedVersion;
        }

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

        public synchronized boolean isInFlight(final PsdFileRevision revision) {
            return Objects.equals(inFlightRevision, revision);
        }

        public synchronized boolean isConsumed(final PsdFileRevision revision) {
            return Objects.equals(lastConsumedRevision, revision);
        }

        public synchronized RawImageId rawImageId() {
            return currentRawImageId;
        }

        public boolean matchesContext(final String binding, final ModelId modelId, final long generation) {
            return key.binding().equals(binding) && key.modelId().equals(modelId) && key.generation() == generation;
        }

        public boolean matchesRelationContext(final String binding, final long generation) {
            return key.binding().equals(binding) && key.generation() == generation;
        }

        public synchronized PsdEditFile reopenableFile() {
            return isReopenable() ? file : null;
        }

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
