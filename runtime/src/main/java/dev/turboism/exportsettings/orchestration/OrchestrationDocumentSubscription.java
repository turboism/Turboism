package dev.turboism.exportsettings.orchestration;

/**
 * Subscription seam for host project/document lifecycle transitions used to wake
 * document-bind and copy-close waits without polling.
 */
@FunctionalInterface
public interface OrchestrationDocumentSubscription {

    /**
     * Subscribes {@code onLifecycleEvent} until the returned handle is closed.
     *
     * @param onLifecycleEvent callback invoked whenever a document lifecycle event occurs
     * @return handle that unsubscribes when closed
     */
    AutoCloseable subscribe(Runnable onLifecycleEvent);
}
