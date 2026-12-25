package dev.turboism.sdk.action;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-owned observation that an action was accepted for asynchronous execution.
 *
 * <p>The record itself is the accepted-invocation fact. Its nested states report the phases
 * around that fact: {@link Before} when the runtime accepts the invocation, {@link On} when the
 * handler actually starts on the scheduler, and {@link After} when it settles. All three are
 * asynchronous observations, so a subscriber can never veto or mutate the invocation.</p>
 *
 * @param pluginId the plugin that registered the action, never blank
 * @param actionId the invoked action id, never blank
 * @param uiEvent the UI event that carried the invocation, empty for programmatic calls
 * @param contextMenuInvocation whether a context-menu selection triggered the invocation
 * @param panelTabInvocation whether a panel-tab selection triggered the invocation
 */
public record ActionInvocationEvent(
        String pluginId,
        String actionId,
        Optional<UiActionEvent> uiEvent,
        boolean contextMenuInvocation,
        boolean panelTabInvocation)
        implements TurboismEvent {

    /**
     * Creates a new {@code ActionInvocationEvent} instance.
     *
     * @param pluginId the plugin ID
     * @param actionId the action ID
     * @param uiEvent the UI event
     * @param contextMenuInvocation the context menu invocation
     * @param panelTabInvocation the panel tab invocation
     */
    public ActionInvocationEvent {
        pluginId = requireText(pluginId, "pluginId");
        actionId = requireText(actionId, "actionId");
        uiEvent = Objects.requireNonNull(uiEvent, "uiEvent");
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    /**
     * Sealed event family covering the asynchronous {@link Before}, {@link On}, and {@link After}
     * phase observations for an action invocation.
     */
    public sealed interface Family extends TurboismEvent permits Before, On, After {}

    /**
     * State published when the runtime accepted the invocation and scheduled the handler.
     *
     * @param invocation the invocation
     */
    public record Before(ActionInvocationEvent invocation) implements Family {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param invocation the invocation
         */
        public Before {
            invocation = Objects.requireNonNull(invocation, "invocation");
        }
    }

    /**
     * State published when the handler begins executing on the scheduler lane.
     *
     * @param invocation the invocation
     */
    public record On(ActionInvocationEvent invocation) implements Family {
        /**
         * Creates a new {@code On} instance.
         *
         * @param invocation the invocation
         */
        public On {
            invocation = Objects.requireNonNull(invocation, "invocation");
        }
    }

    /**
     * State published after the handler settled, successfully or not.
     *
     * @param invocation the invocation this state reports
     * @param succeeded whether the handler returned normally
     * @param durationNanos handler wall-clock duration, never negative
     * @param failureType the thrown exception's type name, empty on success
     */
    public record After(
            ActionInvocationEvent invocation, boolean succeeded, long durationNanos, Optional<String> failureType)
            implements Family {
        /**
         * Creates a new {@code After} instance.
         *
         * @param invocation the invocation
         * @param succeeded the succeeded
         * @param durationNanos the duration nanos
         * @param failureType the failure type
         */
        public After {
            invocation = Objects.requireNonNull(invocation, "invocation");
            failureType = Objects.requireNonNull(failureType, "failureType");
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("durationNanos must not be negative");
            }
            if (succeeded && failureType.isPresent()) {
                throw new IllegalArgumentException("failureType must be empty when the handler succeeded");
            }
        }
    }
}
