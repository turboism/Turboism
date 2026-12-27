package dev.turboism.sdk.event;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Objects;
import java.util.Optional;

/**
 * Marker for a typed event that may be delivered through Turboism's plugin
 * event system.
 *
 * <p>Turboism stratifies concrete SDK event families into two explicit tiers:</p>
 * <ul>
 *   <li><b>Three-phase lifecycle / operation events</b>: state-mutating or
 *       lifecycle operations expose {@code Before}, {@code On}, and {@code After}
 *       phases. {@code Before} phases are dispatched synchronously before the
 *       target operation executes.</li>
 *   <li><b>Single-point fact / telemetry observation events</b>: pure telemetry,
 *       snapshots, and point-in-time notifications remain single-record contracts
 *       without artificial {@code Before}/{@code After} wrappers.</li>
 * </ul>
 *
 * <p>Every concrete SDK event class declares its authoritative delivery contract via
 * {@link Delivery}. Compile-time annotation processing, runtime subscription validation,
 * runtime publication checks, and Python gateway dispatch all derive from this single
 * source of truth.</p>
 */
public interface TurboismEvent extends EventBus.TurboismEvent {

    /**
     * Authoritative delivery mode declared by a concrete {@link TurboismEvent} contract.
     */
    enum DeliveryMode {
        /**
         * Dispatched asynchronously through the per-owner event mailbox.
         * Supports both {@link EventThreadAffinity#ASYNC} and {@link EventThreadAffinity#UI}.
         */
        ASYNC,

        /**
         * Dispatched synchronously on the triggering thread for read-only observation.
         * Java subscribers run synchronously on the publisher's thread and must not declare
         * {@link EventThreadAffinity#UI}; Python subscribers receive one-way asynchronous
         * notifications to preserve host UI responsiveness.
         */
        SYNCHRONOUS_OBSERVATION,

        /**
         * Dispatched synchronously on the triggering thread as a lifecycle barrier
         * (for example editor exit and project-file lifecycle phases).
         * Both Java and Python subscribers complete synchronously before the host phase
         * proceeds, subject to bounded timeout and shutdown/unload deadlock protection.
         * Subscribers must not declare {@link EventThreadAffinity#UI}.
         */
        SYNCHRONOUS_LIFECYCLE_BARRIER,

        /**
         * Dispatched synchronously on the triggering thread inside a callback scope for
         * veto or candidate transformation ({@link CancellableEvent}).
         * Both Java and Python subscribers execute synchronously and must not declare
         * {@link EventThreadAffinity#UI}.
         */
        SYNCHRONOUS_INTERCEPT;

        /**
         * Reports whether this delivery mode executes synchronously on the triggering thread.
         *
         * @return {@code true} for all synchronous modes, {@code false} for {@link #ASYNC}
         */
        public boolean isSynchronous() {
            return this != ASYNC;
        }

        /**
         * Reports whether Python plugin subscribers must wait synchronously for this delivery mode.
         *
         * @return {@code true} for {@link #SYNCHRONOUS_INTERCEPT} and
         *     {@link #SYNCHRONOUS_LIFECYCLE_BARRIER}, {@code false} otherwise
         */
        public boolean isPythonSynchronous() {
            return this == SYNCHRONOUS_INTERCEPT || this == SYNCHRONOUS_LIFECYCLE_BARRIER;
        }
    }

    /**
     * Declares the authoritative {@link DeliveryMode} for a {@link TurboismEvent} type.
     */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Delivery {

        /**
         * Returns the delivery mode for the annotated event type.
         *
         * @return the declared delivery mode
         */
        DeliveryMode value();
    }

    /**
     * Returns the declared {@link DeliveryMode} of {@code eventType}, if any.
     *
     * <p>An explicit {@link Delivery} annotation directly on {@code eventType} takes precedence.
     * Otherwise, any subtype of {@link CancellableEvent} resolves to
     * {@link DeliveryMode#SYNCHRONOUS_INTERCEPT}.</p>
     *
     * @param eventType candidate event class or interface, may be {@code null}
     * @return the declared delivery mode, or empty when none is declared
     */
    static Optional<DeliveryMode> declaredDeliveryMode(final Class<?> eventType) {
        if (eventType == null) {
            return Optional.empty();
        }
        final Delivery declared = eventType.getDeclaredAnnotation(Delivery.class);
        if (declared != null) {
            return Optional.of(declared.value());
        }
        if (CancellableEvent.class.isAssignableFrom(eventType)) {
            return Optional.of(DeliveryMode.SYNCHRONOUS_INTERCEPT);
        }
        return Optional.empty();
    }

    /**
     * Reports whether {@code eventType} itself declares a synchronous delivery contract.
     *
     * @param eventType candidate event class or interface, may be {@code null}
     * @return {@code true} when {@code eventType} is delivered synchronously on the triggering thread
     */
    static boolean isSynchronous(final Class<?> eventType) {
        return declaredDeliveryMode(eventType).map(DeliveryMode::isSynchronous).orElse(false);
    }

    /**
     * Reports whether subscribing to {@code eventType} can receive any synchronous event, either
     * because {@code eventType} itself is synchronous or because it is a supertype or sealed event
     * family root that includes synchronous concrete subtypes.
     *
     * @param eventType candidate event class or interface, may be {@code null}
     * @return {@code true} if {@code eventType} is synchronous or can match synchronous subtypes
     */
    static boolean includesSynchronousSubtypes(final Class<?> eventType) {
        if (eventType == null) {
            return false;
        }
        if (eventType == EventBus.TurboismEvent.class || eventType == TurboismEvent.class) {
            return true;
        }
        if (isSynchronous(eventType)) {
            return true;
        }
        final Class<?>[] permitted = eventType.getPermittedSubclasses();
        if (permitted != null) {
            for (Class<?> sub : permitted) {
                if (includesSynchronousSubtypes(sub)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reports whether {@code threadAffinity} is permitted when subscribing to {@code eventType}.
     *
     * <p>{@link EventThreadAffinity#UI} is rejected for any synchronous event type and for any
     * supertype or family root that includes synchronous subtypes.</p>
     *
     * @param eventType candidate subscribed event class or interface
     * @param threadAffinity requested delivery thread affinity
     * @return {@code true} when the subscription affinity is valid for {@code eventType}
     */
    static boolean allowsThreadAffinity(final Class<?> eventType, final EventThreadAffinity threadAffinity) {
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        final EventThreadAffinity affinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        return affinity != EventThreadAffinity.UI || !includesSynchronousSubtypes(type);
    }
}
