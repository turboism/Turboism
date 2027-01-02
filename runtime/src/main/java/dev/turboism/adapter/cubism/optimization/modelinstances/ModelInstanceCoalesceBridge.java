package dev.turboism.adapter.cubism.optimization.modelinstances;

import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Loader-neutral state machine for coalescing redundant post-commit native model-instance updates.
 *
 * <p>The injected host bytecode only reads JDK functional-interface slots from system
 * properties. Updates inside an active edit group always run because multi-object edits
 * (such as Inspector Clipping ID or property loops) prepare all undo entries upfront and
 * mutate each object without advancing the undo count. A successful significant edit becomes
 * the committed token, which suppresses the common "publish inside the edit, publish again
 * after {@code endEdit}" pattern. Undo and redo invalidate both tokens, so a restored model
 * is always republished.</p>
 *
 * <p>Any reflection, host-shape or callback failure falls back to the unmodified
 * native path. Counters are exposed through {@value #STATS_PROPERTY}.</p>
 */
public final class ModelInstanceCoalesceBridge implements AutoCloseable {

    /** Opt-out switch; coalescing is enabled unless this property is {@code false}. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.modelInstanceCoalesce";

    /** Entry slot for {@code Predicate<Object>} receiving the native {@code CModelSource}. */
    public static final String UPDATE_CALLBACK_PROPERTY = "turboism.model-instance-coalesce.update";

    /** Normal-return slot for {@code Consumer<Object>} receiving the native {@code CModelSource}. */
    public static final String AFTER_UPDATE_PROPERTY = "turboism.model-instance-coalesce.after-update";

    /** Entry slot for {@code Consumer<Object>} receiving the committing {@code ACEditMode}. */
    public static final String COMMIT_CALLBACK_PROPERTY = "turboism.model-instance-coalesce.commit";

    /** Normal-return slot for {@code Consumer<Object>} receiving the committing {@code ACEditMode}. */
    public static final String AFTER_COMMIT_PROPERTY = "turboism.model-instance-coalesce.after-commit";

    /** Entry slot for {@code Consumer<Object>} receiving the invalidating {@code CUndoManager}. */
    public static final String INVALIDATE_CALLBACK_PROPERTY = "turboism.model-instance-coalesce.invalidate";

    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.model-instance-coalesce.stats";

    private static volatile boolean configuredDefault = true;
    private static volatile boolean preferenceEnabled = resolveEnabledByPreference();

    /** Installed bridge whose thread-local tokens explicit writers may invalidate. */
    private static final java.util.concurrent.atomic.AtomicReference<ModelInstanceCoalesceBridge> ACTIVE =
            new java.util.concurrent.atomic.AtomicReference<>();

    private final Host host;
    private final Consumer<Runnable> eventScheduler;
    private final AtomicBoolean active = new AtomicBoolean();
    private final ThreadLocal<ThreadState> states = ThreadLocal.withInitial(ThreadState::new);
    private final Predicate<Object> updateCallback = this::beforeUpdate;
    private final Consumer<Object> afterUpdate = this::afterUpdate;
    private final Consumer<Object> commitCallback = this::beforeCommit;
    private final Consumer<Object> afterCommitCallback = this::afterCommit;
    private final Consumer<Object> invalidateCallback = ignored -> invalidate();
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final LongAdder updates = new LongAdder(),
            skipped = new LongAdder(),
            committed = new LongAdder(),
            invalidations = new LongAdder(),
            failures = new LongAdder();
    private Properties installedProperties;
    private volatile boolean closed;

    /**
     * Resolves the small stable host surface used by the coalescer.
     *
     * @param loader the admitted host loader
     * @throws ReflectiveOperationException when any dependency is absent or mistyped
     */
    public ModelInstanceCoalesceBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(ReflectiveHost.resolve(Objects.requireNonNull(loader, "loader")), SwingUtilities::invokeLater);
    }

    ModelInstanceCoalesceBridge(final Host host) {
        this(host, SwingUtilities::invokeLater);
    }

    ModelInstanceCoalesceBridge(final Host host, final Consumer<Runnable> eventScheduler) {
        this.host = Objects.requireNonNull(host, "host");
        this.eventScheduler = Objects.requireNonNull(eventScheduler, "eventScheduler");
    }

    /**
     * Updates the persisted-config fallback used when {@link #ENABLE_PROPERTY} is unset.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshPreference();
    }

    /**
     * Re-evaluates persisted preference and JVM overrides into the cached hot-path flag.
     *
     * @return {@code true} when model-instance coalescing is enabled
     */
    public static boolean refreshPreference() {
        final boolean enabled = resolveEnabledByPreference();
        preferenceEnabled = enabled;
        return enabled;
    }

    /**
     * Whether the preference and any local override permit coalescing.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        return preferenceEnabled;
    }

    private static boolean resolveEnabledByPreference() {
        try {
            final String explicit = System.getProperty(ENABLE_PROPERTY);
            return explicit == null ? configuredDefault : Boolean.parseBoolean(explicit);
        } catch (SecurityException denied) {
            return false;
        }
    }

    /** Occupies every callback slot; refuses to replace another installation. */
    public synchronized void install() {
        if (active.get()) throw new IllegalStateException("model-instance coalescing already installed");
        refreshPreference();
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : propertyKeys()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException("model-instance coalescing slots occupied: " + key);
                }
            }
            try {
                HostSlotRegistry.put(properties, UPDATE_CALLBACK_PROPERTY, updateCallback);
                HostSlotRegistry.put(properties, AFTER_UPDATE_PROPERTY, afterUpdate);
                HostSlotRegistry.put(properties, COMMIT_CALLBACK_PROPERTY, commitCallback);
                HostSlotRegistry.put(properties, AFTER_COMMIT_PROPERTY, afterCommitCallback);
                HostSlotRegistry.put(properties, INVALIDATE_CALLBACK_PROPERTY, invalidateCallback);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                installedProperties = properties;
                active.set(true);
                ACTIVE.set(this);
            } catch (RuntimeException | Error failure) {
                removeSlots(properties);
                throw failure;
            }
        }
    }

    private static String[] propertyKeys() {
        return new String[] {
            UPDATE_CALLBACK_PROPERTY,
            AFTER_UPDATE_PROPERTY,
            COMMIT_CALLBACK_PROPERTY,
            AFTER_COMMIT_PROPERTY,
            INVALIDATE_CALLBACK_PROPERTY,
            STATS_PROPERTY
        };
    }

    /**
     * Decides whether the entering update is an exact repeat of the last executed one.
     *
     * @param source native {@code CModelSource}
     * @return true only when the native body can be skipped safely
     */
    boolean beforeUpdate(final Object source) {
        if (closed || !active.get() || !enabledByPreference()) return false;
        updates.increment();
        try {
            final ThreadState state = states.get();
            final Object document = host.document(source);
            if (document == null) {
                state.pending = null;
                return false;
            }
            final Object editMode = host.editMode(document);
            if (editMode != null && host.editing(editMode)) {
                final Object undo = host.currentUndo(editMode);
                if (undo == null) {
                    state.pending = null;
                    return false;
                }
                // Multi-object inspector edits mutate sources under a fixed upfront undo count,
                // so every in-edit update must run and publish its latest token.
                state.pending = new Token(document, undo, host.editCount(undo));
                return false;
            }
            final Token justCommitted = state.justCommitted;
            if (justCommitted == null) {
                state.pending = null;
                return false;
            }
            final Object committedDocument = justCommitted.document();
            final Object committedGroup = justCommitted.group();
            if (committedDocument != document
                    || !matches(committedDocument, committedGroup, justCommitted.editCount(), state.lastExecuted)) {
                state.pending = null;
                return false;
            }
            state.pending = null;
            skipped.increment();
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    /** Commits the token captured at entry only after the native body returned normally. */
    void afterUpdate(final Object source) {
        OptimizationRuntimeSignals.bumpPaletteModelEpoch();
        final ThreadState state = states.get();
        final Token pending = state.pending;
        state.pending = null;
        if (pending != null) state.lastExecuted = pending;
    }

    /** Captures the edit group before a significant edit updates the document timestamp. */
    void beforeCommit(final Object editMode) {
        if (closed || !active.get()) return;
        final ThreadState state = states.get();
        try {
            final Object undo = host.currentUndo(editMode);
            if (undo == null) {
                state.pendingCommit = null;
                return;
            }
            state.pendingCommit = new Token(host.editDocument(editMode), undo, host.editCount(undo));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            state.pendingCommit = null;
            failures.increment();
        }
    }

    /** Publishes the committed token after the significant-edit timestamp update returns. */
    void afterCommit(final Object editMode) {
        OptimizationRuntimeSignals.bumpPaletteModelEpoch();
        final ThreadState state = states.get();
        final Token pending = state.pendingCommit;
        state.pendingCommit = null;
        if (pending != null) {
            state.justCommitted = pending;
            committed.increment();
            try {
                eventScheduler.accept(() -> clearJustCommitted(state, pending));
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                state.justCommitted = null;
            }
        }
    }

    private static void clearJustCommitted(final ThreadState state, final Token token) {
        if (state.justCommitted == token) state.justCommitted = null;
        final Token lastExecuted = state.lastExecuted;
        if (lastExecuted != null && (lastExecuted == token || same(lastExecuted, token) || lastExecuted.isCleared())) {
            state.lastExecuted = null;
        }
    }

    /** Undo/redo restore an older model state; no cached token may survive them. */
    void invalidate() {
        OptimizationRuntimeSignals.bumpPaletteModelEpoch();
        final ThreadState state = states.get();
        state.pending = null;
        state.pendingCommit = null;
        state.lastExecuted = null;
        state.justCommitted = null;
        invalidations.increment();
    }

    /** Resets every thread-visible token; intended for the close path and tests. */
    void reset() {
        refreshPreference();
        states.remove();
        updates.reset();
        skipped.reset();
        committed.reset();
        invalidations.reset();
        failures.reset();
    }

    boolean hasLastExecuted() {
        return states.get().lastExecuted != null;
    }

    static boolean same(final Token left, final Token right) {
        if (left == null || right == null) return false;
        return matches(left.document(), left.group(), left.editCount(), right);
    }

    private static boolean matches(final Object document, final Object group, final int editCount, final Token other) {
        return other != null
                && document != null
                && group != null
                && document == other.document()
                && group == other.group()
                && editCount == other.editCount();
    }

    /**
     * Snapshot for diagnostics and tests.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        return Map.of(
                "updates", updates.sum(),
                "skipped", skipped.sum(),
                "committedTokens", committed.sum(),
                "invalidations", invalidations.sum(),
                "failures", failures.sum());
    }

    /**
     * Invalidates the calling thread's coalescing tokens after an explicit model mutation.
     *
     * <p>A writer that changes stored geometry without changing the native edit group or
     * undo count is invisible to the duplicate token. The next update must still run, so
     * such writers clear the token before requesting evaluation. The call is a no-op when
     * coalescing is not installed.</p>
     */
    public static void invalidateCurrentThread() {
        OptimizationRuntimeSignals.bumpPaletteModelEpoch();
        final ModelInstanceCoalesceBridge bridge = ACTIVE.get();
        if (bridge != null) {
            bridge.invalidate();
        }
    }

    /** Clears all owned slots; outstanding callbacks immediately fall back to native. */
    @Override
    public synchronized void close() {
        ACTIVE.compareAndSet(this, null);
        closed = true;
        active.set(false);
        states.remove();
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                removeSlots(properties);
            }
        }
    }

    private void removeSlots(final Properties properties) {
        HostSlotRegistry.remove(properties, UPDATE_CALLBACK_PROPERTY, updateCallback);
        HostSlotRegistry.remove(properties, AFTER_UPDATE_PROPERTY, afterUpdate);
        HostSlotRegistry.remove(properties, COMMIT_CALLBACK_PROPERTY, commitCallback);
        HostSlotRegistry.remove(properties, AFTER_COMMIT_PROPERTY, afterCommitCallback);
        HostSlotRegistry.remove(properties, INVALIDATE_CALLBACK_PROPERTY, invalidateCallback);
        HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
    }

    static final class Token {
        private final WeakReference<Object> document;
        private final WeakReference<Object> group;
        private final int editCount;

        Token(final Object document, final Object group, final int editCount) {
            this.document = new WeakReference<>(document);
            this.group = new WeakReference<>(group);
            this.editCount = editCount;
        }

        Object document() {
            return document.get();
        }

        Object group() {
            return group.get();
        }

        int editCount() {
            return editCount;
        }

        boolean isCleared() {
            return document.get() == null || group.get() == null;
        }
    }

    private static final class ThreadState {
        private Token pending;
        private Token pendingCommit;
        private Token lastExecuted;
        private Token justCommitted;
    }

    /** Minimal host surface, kept separate so the state machine is unit-testable. */
    interface Host {
        Object document(Object source);

        Object editMode(Object document);

        boolean editing(Object editMode);

        Object currentUndo(Object editMode);

        int editCount(Object undo);

        Object editDocument(Object editMode);
    }

    record ReflectiveHost(
            MethodHandle document,
            MethodHandle editMode,
            MethodHandle editing,
            MethodHandle currentUndo,
            MethodHandle editCount,
            MethodHandle editDocument)
            implements Host {

        /** Erased receiver-first shape of every reference-returning seam. */
        private static final MethodType REFERENCE = MethodType.methodType(Object.class, Object.class);

        /** Erased receiver-first shape of {@code isEditing()}. */
        private static final MethodType FLAG = MethodType.methodType(boolean.class, Object.class);

        /** Erased receiver-first shape of {@code getEditCount()}. */
        private static final MethodType COUNT = MethodType.methodType(int.class, Object.class);

        static ReflectiveHost resolve(final ClassLoader loader) throws ReflectiveOperationException {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader("model-instance-coalesce", loader);
            return new ReflectiveHost(
                    binder.virtual("getDocument", REFERENCE),
                    binder.virtual("getCurrentEditMode", REFERENCE),
                    binder.virtual("isEditing", FLAG),
                    binder.virtual("getCurrentUndo", REFERENCE),
                    binder.virtual("getEditCount", COUNT),
                    binder.virtual("getDoc", REFERENCE));
        }

        @Override
        public Object document(final Object source) {
            return invokeReference(document, source);
        }

        @Override
        public Object editMode(final Object document) {
            return invokeReference(editMode, document);
        }

        @Override
        public boolean editing(final Object editMode) {
            return invokeFlag(this.editing, editMode);
        }

        @Override
        public Object currentUndo(final Object editMode) {
            return invokeReference(currentUndo, editMode);
        }

        @Override
        public int editCount(final Object undo) {
            return invokeCount(editCount, undo);
        }

        @Override
        public Object editDocument(final Object editMode) {
            return invokeReference(editDocument, editMode);
        }

        private static Object invokeReference(final MethodHandle handle, final Object receiver) {
            try {
                return (Object) handle.invokeExact(receiver);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }

        private static boolean invokeFlag(final MethodHandle handle, final Object receiver) {
            try {
                return (boolean) handle.invokeExact(receiver);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }

        private static int invokeCount(final MethodHandle handle, final Object receiver) {
            try {
                return (int) handle.invokeExact(receiver);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException(failure);
            }
        }
    }
}
