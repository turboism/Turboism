package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one no-argument write {@link EditorCommand} that is not routed to a
 * narrower domain lifecycle event family.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the command invokes the host Swing menu item ({@code item.doClick(0)}), so a subscriber
 * holding {@code turboism.cubism.editor-command.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the command before any host state is modified.
 * {@link Before} is published synchronously once admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface EditorCommandLifecycleEvent extends TurboismEvent
        permits EditorCommandLifecycleEvent.Before,
                EditorCommandLifecycleEvent.BeforeVeto,
                EditorCommandLifecycleEvent.On,
                EditorCommandLifecycleEvent.After {

    /**
     * Returns the no-argument {@link EditorCommand} this lifecycle state describes.
     *
     * @return the editor command
     */
    EditorCommand command();

    /**
     * Returns the functional category of the editor command.
     *
     * @return the command category
     */
    Category category();

    /**
     * Returns an optional human-readable detail describing the command context.
     *
     * @return the detail, empty when not applicable
     */
    Optional<String> detail();

    /** Coarse functional category of a no-argument write {@link EditorCommand}. */
    enum Category {
        /** Batch or selection visibility and lock state mutations. */
        VISIBILITY_AND_LOCK,
        /** Selection-changing editor commands. */
        SELECTION,
        /** Mesh editor mode, stroke mesh, and mesh tool commands. */
        MESH_EDIT,
        /** Deformer, warp/free-deform handler, and deform-brush commands. */
        DEFORMER_AND_HANDLER,
        /** ArtPath creation, binding, calibration, and sampling commands. */
        ART_PATH,
        /** Glue binding, unbinding, enablement, and skinning commands. */
        GLUE,
        /** Parameter, parameter controller, bookmark, and keyform commands. */
        PARAMETER_AND_KEYFORM,
        /** Timeline, animation scene, playback, and onion-skin commands. */
        TIMELINE_AND_ANIMATION,
        /** Solo display mode and modeling guide commands. */
        SOLO_AND_GUIDE,
        /** Palette, tab, canvas, and edit-mode workspace commands. */
        PALETTE_AND_WORKSPACE,
        /** General no-argument write commands not matching a narrower category. */
        GENERAL
    }

    /**
     * State published synchronously when an admitted editor command execution starts.
     *
     * @param command the editor command starting
     * @param category the command category
     * @param detail optional command context detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(EditorCommand command, Category category, Optional<String> detail)
            implements EditorCommandLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param command the editor command
         * @param category the command category
         * @param detail optional command context detail
         */
        public Before {
            command = Objects.requireNonNull(command, "command");
            category = Objects.requireNonNull(category, "category");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-dispatch veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.editor-command.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the editor command before the
     * host menu item is invoked. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements EditorCommandLifecycleEvent, CancellableEvent {

        private final EditorCommand command;
        private final Category category;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param command the editor command about to run
         * @param category the command category
         * @param detail optional command context detail
         */
        public BeforeVeto(final EditorCommand command, final Category category, final Optional<String> detail) {
            this(command, category, detail, null);
        }

        private BeforeVeto(
                final EditorCommand command,
                final Category category,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.command = Objects.requireNonNull(command, "command");
            this.category = Objects.requireNonNull(category, "category");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous editor command veto.
         *
         * @param command the editor command about to run
         * @param category the command category
         * @param detail optional command context detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final EditorCommand command, final Category category, final Optional<String> detail) {
            return new Callback(command, category, detail);
        }

        @Override
        public EditorCommand command() {
            return command;
        }

        @Override
        public Category category() {
            return category;
        }

        @Override
        public Optional<String> detail() {
            return detail;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
            cancellationReason = reason;
        }

        @Override
        public boolean isCancelled() {
            return cancellationReason != null;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(cancellationReason);
        }

        /** One Runtime-owned mutable callback scope. */
        @CubismEditor(from = "5.0.00")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final EditorCommand command, final Category category, final Optional<String> detail) {
                event = new BeforeVeto(command, category, detail, scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
             *
             * @return the event
             */
            public BeforeVeto event() {
                scope.requireOpen();
                return event;
            }

            @Override
            public void close() {
                scope.close();
            }
        }

        private static final class CallbackScope {
            private final Thread ownerThread;
            private boolean open = true;

            private CallbackScope(final Thread ownerThread) {
                this.ownerThread = ownerThread;
            }

            private void requireOpen() {
                if (!open || Thread.currentThread() != ownerThread) {
                    throw new IllegalStateException(
                            "Editor command before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the editor command has been executed by the host.
     *
     * @param command the editor command that ran
     * @param category the command category
     * @param detail optional command context detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(EditorCommand command, Category category, Optional<String> detail)
            implements EditorCommandLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param command the editor command
         * @param category the command category
         * @param detail optional command context detail
         */
        public On {
            command = Objects.requireNonNull(command, "command");
            category = Objects.requireNonNull(category, "category");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the editor command settles.
     *
     * @param command the editor command that settled
     * @param category the command category
     * @param detail optional command context detail
     * @param succeeded whether the command completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(EditorCommand command, Category category, Optional<String> detail, boolean succeeded)
            implements EditorCommandLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param command the editor command
         * @param category the command category
         * @param detail optional command context detail
         * @param succeeded whether the command completed successfully
         */
        public After {
            command = Objects.requireNonNull(command, "command");
            category = Objects.requireNonNull(category, "category");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
