package dev.turboism.adapter.cubism.customtree;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Shared lifecycle and fail-closed dispatch support for loader-neutral custom-tree property bridges.
 */
public final class CustomTreeSlotBridgeSupport {

    /** Throwing two-argument callback adapted into a safe {@link BiConsumer} slot. */
    @FunctionalInterface
    public interface ThrowingBiConsumer {
        /**
         * Handles the hook invocation.
         *
         * @param first first hook argument
         * @param second second hook argument
         * @throws Throwable on host reflection failure
         */
        void accept(Object first, Object second) throws Throwable;
    }

    /** Throwing one-argument callback adapted into a safe {@link Consumer} slot. */
    @FunctionalInterface
    public interface ThrowingConsumer {
        /**
         * Handles the hook invocation.
         *
         * @param value hook argument
         * @throws Throwable on host reflection failure
         */
        void accept(Object value) throws Throwable;
    }

    /** Throwing predicate adapted into a safe {@link Predicate} slot. */
    @FunctionalInterface
    public interface ThrowingPredicate {
        /**
         * Evaluates the hook predicate.
         *
         * @param value hook argument
         * @return evaluation result
         * @throws Throwable on host reflection failure
         */
        boolean test(Object value) throws Throwable;
    }

    private final String alreadyInstalledMessage;
    private final String slotOccupiedPrefix;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final Map<String, Object> installedSlots = new LinkedHashMap<>();
    private Properties installedProperties;
    private AutoCloseable uiBridgeHandle;

    /**
     * Creates bridge lifecycle support with domain-specific diagnostic messages.
     *
     * @param alreadyInstalledMessage message thrown when {@link #install} is called twice
     * @param slotOccupiedPrefix prefix for conflict error messages when a slot is already occupied
     */
    public CustomTreeSlotBridgeSupport(final String alreadyInstalledMessage, final String slotOccupiedPrefix) {
        this.alreadyInstalledMessage = Objects.requireNonNull(alreadyInstalledMessage, "alreadyInstalledMessage");
        this.slotOccupiedPrefix = Objects.requireNonNull(slotOccupiedPrefix, "slotOccupiedPrefix");
    }

    /**
     * Wraps a throwing two-argument hook into an active-guarded, fail-closed {@link BiConsumer}.
     *
     * @param action hook callback
     * @return safe {@link BiConsumer} slot handler
     */
    public BiConsumer<Object, Object> biConsumerSlot(final ThrowingBiConsumer action) {
        Objects.requireNonNull(action, "action");
        return (first, second) -> {
            if (!active.get()) {
                return;
            }
            try {
                action.accept(first, second);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        };
    }

    /**
     * Wraps a throwing one-argument hook into an active-guarded, fail-closed {@link Consumer}.
     *
     * @param action hook callback
     * @return safe {@link Consumer} slot handler
     */
    public Consumer<Object> consumerSlot(final ThrowingConsumer action) {
        Objects.requireNonNull(action, "action");
        return value -> {
            if (!active.get()) {
                return;
            }
            try {
                action.accept(value);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        };
    }

    /**
     * Wraps a throwing predicate hook into an active-guarded, fail-closed {@link Predicate}.
     *
     * @param predicate hook predicate
     * @return safe {@link Predicate} slot handler
     */
    public Predicate<Object> predicateSlot(final ThrowingPredicate predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return value -> {
            if (!active.get()) {
                return false;
            }
            try {
                return predicate.test(value);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return false;
            }
        };
    }

    /**
     * Atomically checks for slot conflicts, publishes {@code slots} into
     * {@link HostSlotRegistry#backingProperties()}, installs the UI bridge handle, and registers
     * the coordinator refresh listener. Rolls back published slots if post-publication setup fails.
     *
     * @param slots ordered map of slot keys to handler instances
     * @param uiBridgeInstaller supplier creating the UI bridge handle
     * @param attachRefreshListener action attaching the coordinator refresh listener
     */
    public synchronized void install(
            final Map<String, Object> slots,
            final Supplier<AutoCloseable> uiBridgeInstaller,
            final Runnable attachRefreshListener) {
        Objects.requireNonNull(slots, "slots");
        Objects.requireNonNull(uiBridgeInstaller, "uiBridgeInstaller");
        Objects.requireNonNull(attachRefreshListener, "attachRefreshListener");
        if (active.get()) {
            throw new IllegalStateException(alreadyInstalledMessage);
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : slots.keySet()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException(slotOccupiedPrefix + key);
                }
            }
            for (final Map.Entry<String, Object> entry : slots.entrySet()) {
                HostSlotRegistry.put(properties, entry.getKey(), entry.getValue());
            }
            installedSlots.clear();
            installedSlots.putAll(slots);
            installedProperties = properties;
        }
        try {
            uiBridgeHandle = uiBridgeInstaller.get();
            attachRefreshListener.run();
            active.set(true);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            closeUiBridgeQuietly();
            releaseInstalledSlots();
            throw failure;
        }
    }

    /**
     * Deactivates dispatch, detaches the refresh listener, runs pre-close cleanup, closes the UI
     * bridge handle, and removes all published property slots.
     *
     * @param detachRefreshListener action detaching the coordinator refresh listener
     * @param onBeforeUiBridgeClose cleanup action invoked before closing the UI bridge
     */
    public synchronized void close(final Runnable detachRefreshListener, final Runnable onBeforeUiBridgeClose) {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        detachRefreshListener.run();
        onBeforeUiBridgeClose.run();
        closeUiBridgeQuietly();
        releaseInstalledSlots();
    }

    private void closeUiBridgeQuietly() {
        if (uiBridgeHandle != null) {
            try {
                uiBridgeHandle.close();
            } catch (final Exception ignored) {
                // Close continues so property slots always release cleanly.
            }
            uiBridgeHandle = null;
        }
    }

    private void releaseInstalledSlots() {
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                for (final Map.Entry<String, Object> entry : installedSlots.entrySet()) {
                    HostSlotRegistry.remove(properties, entry.getKey(), entry.getValue());
                }
            }
        }
        installedSlots.clear();
    }
}
