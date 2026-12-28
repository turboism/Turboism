package dev.turboism.sdk.event;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares an instance method as a typed Turboism event subscriber.
 *
 * <p>The method's event parameter selects the concrete event state or event
 * family. The annotation only declares callback participation; dispatch mode,
 * mutation, cancellation, and failure policy belong to the event contract.</p>
 *
 * <p>A subscription takes effect only on plugin <em>entrypoint</em> instances —
 * the classes named by the plugin descriptor's {@code entrypoints} list. An
 * annotated method participates when it is a member of such an entrypoint
 * class, whether declared directly or inherited from a supertype. Annotating a
 * method on a class that can never be an entrypoint — for example a non-public
 * or abstract class with no public concrete subclass — is rejected at compile
 * time by the annotation processor, and annotating arbitrary helper objects
 * does not create a subscription.</p>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SubscribeEvent {

    /**
     * Determines deterministic invocation order among subscribers that are
     * otherwise eligible for the same publication.
     *
     * @return the subscriber priority
     */
    EventPriority priority() default EventPriority.NORMAL;

    /**
     * Declares the thread context used for asynchronous observation deliveries.
     *
     * <p>Defaults to {@link EventThreadAffinity#ASYNC}. Any synchronous event contract
     * ({@link TurboismEvent.DeliveryMode#isSynchronous()}) and any event supertype or sealed
     * family root containing synchronous subtypes must not declare
     * {@link EventThreadAffinity#UI}.</p>
     *
     * @return the subscriber thread affinity
     */
    EventThreadAffinity thread() default EventThreadAffinity.ASYNC;

    /**
     * Declares the exporting plugin identifier for a contracted {@link PluginCustomEvent} topic.
     *
     * <p>This attribute is only permitted when the annotated method parameter is
     * {@link PluginCustomEvent}, and must be paired with a non-blank {@link #eventId()}.
     * Subscribing to {@link PluginCustomEvent} without both non-blank {@code providerId} and
     * {@code eventId}, providing only one attribute, or specifying either attribute on a
     * non-{@link PluginCustomEvent} parameter is rejected at compile time and runtime.</p>
     *
     * @return the custom event provider plugin identifier, or an empty string for typed events
     */
    String providerId() default "";

    /**
     * Declares the exported event topic identifier for a contracted {@link PluginCustomEvent}.
     *
     * <p>This attribute is only permitted when the annotated method parameter is
     * {@link PluginCustomEvent}, and must be paired with a non-blank {@link #providerId()}.
     * Subscribing to {@link PluginCustomEvent} without both non-blank {@code providerId} and
     * {@code eventId}, providing only one attribute, or specifying either attribute on a
     * non-{@link PluginCustomEvent} parameter is rejected at compile time and runtime.</p>
     *
     * @return the custom event topic identifier, or an empty string for typed events
     */
    String eventId() default "";
}
