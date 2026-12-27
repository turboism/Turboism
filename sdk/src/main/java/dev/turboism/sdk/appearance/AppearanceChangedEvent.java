package dev.turboism.sdk.appearance;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned observation published after the effective appearance changes, carrying both sides
 * of the transition and the plugin that caused it.
 *
 * <p>The record is the settled change. Its nested states report the surrounding phases:
 * {@link Before} is a synchronous observation ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION})
 * dispatched on the calling thread announcing the transition the coordinator is about to attempt
 * (non-cancellable and must not block the host thread), {@link On} is an asynchronous observation
 * ({@link TurboismEvent.DeliveryMode#ASYNC}) reporting the appearance that became effective, and
 * {@link After} is an asynchronous observation reporting the settled change together with whether
 * it reached its requested result. An appearance subscriber never vetoes the host apply.</p>
 *
 * <p>The compact constructor rejects {@code null} components and a blank origin plugin id.</p>
 *
 * @param previous the appearance status in force before the change
 * @param current the appearance status in force after the change
 * @param originPluginId the plugin whose request caused the change, never blank
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record AppearanceChangedEvent(AppearanceStatus previous, AppearanceStatus current, String originPluginId)
        implements TurboismEvent {
    /**
     * Creates a new {@code AppearanceChangedEvent} instance.
     *
     * @param previous the previous
     * @param current the current
     * @param originPluginId the origin plugin ID
     */
    public AppearanceChangedEvent {
        previous = Objects.requireNonNull(previous, "previous");
        current = Objects.requireNonNull(current, "current");
        Objects.requireNonNull(originPluginId, "originPluginId");
        if (originPluginId.isBlank()) {
            throw new IllegalArgumentException("originPluginId must not be blank");
        }
    }

    /**
     * Sealed event family covering the synchronous {@link Before} observation
     * ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION}; non-cancellable and must not
     * block the host thread) and the asynchronous {@link On} and {@link After} phase observations
     * ({@link TurboismEvent.DeliveryMode#ASYNC}) for an appearance transition.
     */
    public sealed interface Family extends TurboismEvent permits Before, On, After {}

    /**
     * State published when the coordinator decided to apply {@code target}.
     *
     * @param previous the appearance status in force before the attempt
     * @param target the appearance status the apply is expected to install
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    public record Before(AppearanceStatus previous, AppearanceStatus target) implements Family {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param previous the previous
         * @param target the target
         */
        public Before {
            previous = Objects.requireNonNull(previous, "previous");
            target = Objects.requireNonNull(target, "target");
        }
    }

    /**
     * State published when {@code current} became the effective appearance.
     *
     * @param current the appearance status in force
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record On(AppearanceStatus current) implements Family {
        /**
         * Creates a new {@code On} instance.
         *
         * @param current the current
         */
        public On {
            current = Objects.requireNonNull(current, "current");
        }
    }

    /**
     * State published after the appearance change settled.
     *
     * <p>Every {@code Before} is paired with exactly one {@code After}. {@code succeeded} reports
     * whether the transition reached its requested result: a no-change apply, a rolled-back failed
     * apply, and a failed or unchanged restore settle as {@code succeeded == false}, and those
     * branches publish no {@link On} phase because the effective appearance never changed.</p>
     *
     * @param change the settled transition
     * @param succeeded whether the transition reached its requested result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record After(AppearanceChangedEvent change, boolean succeeded) implements Family {
        /**
         * Creates a new {@code After} instance.
         *
         * @param change the change
         * @param succeeded whether the transition reached its requested result
         */
        public After {
            change = Objects.requireNonNull(change, "change");
        }

        /**
         * Creates a settled {@code After} for a transition that reached its requested result.
         *
         * <p>Retained so existing {@code new AppearanceChangedEvent.After(change)} callers keep
         * compiling and keep linking against the same constructor descriptor.</p>
         *
         * @param change the change
         */
        public After(final AppearanceChangedEvent change) {
            this(change, true);
        }
    }
}
