package dev.turboism.bootstrap;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Manages a {@link VerifiedInstall}'s {@link BridgeLayer} across eager and pure-lazy weaves.
 *
 * <p>For eager hooks (at least one already-loaded target class), the bridge is created and
 * installed strictly before transformer registration. For pure-lazy hooks (only
 * {@link WeaveTarget#onLoad} targets), bridge construction and installation are deferred until the
 * first runtime slot lookup triggers {@link #ensureLazyMaterialized()} via
 * {@link HostSlotRegistry#registerLazyInitializer(String, Runnable)}.</p>
 *
 * @param <T> the bound contract type
 */
final class LazyBridgeHandle<T> {

    private final String feature;
    private final BridgeFactory<T> factory;
    private final T contract;
    private final InstallContext context;
    private final Consumer<Throwable> lazyFailureHandler;
    private final Object lock = new Object();
    private final List<AutoCloseable> lazySlotInitializers = new CopyOnWriteArrayList<>();

    private volatile BridgeLayer bridge;
    private volatile boolean installed;
    private volatile boolean lazyMode;
    private volatile boolean lazyFailed;
    private volatile boolean closing;

    LazyBridgeHandle(
            final String feature,
            final BridgeFactory<T> factory,
            final T contract,
            final InstallContext context,
            final Consumer<Throwable> lazyFailureHandler) {
        this.feature = Objects.requireNonNull(feature, "feature");
        this.factory = Objects.requireNonNull(factory, "factory");
        this.contract = contract;
        this.context = Objects.requireNonNull(context, "context");
        this.lazyFailureHandler = Objects.requireNonNull(lazyFailureHandler, "lazyFailureHandler");
    }

    void enableLazyMode() {
        lazyMode = true;
    }

    boolean shouldCaptureLazySlots() {
        return lazyMode && !installed && !lazyFailed && !closing;
    }

    boolean isMaterialized() {
        return bridge != null;
    }

    void materializeAndInstallEagerly() throws Exception {
        final BridgeLayer created;
        synchronized (lock) {
            if (closing) {
                throw new IllegalStateException(feature + " handle is already closed");
            }
            if (bridge == null) {
                bridge = Objects.requireNonNull(
                        factory.create(contract, context), feature + " bridge factory returned null");
            }
            created = bridge;
        }
        if (!installed) {
            created.install();
            installed = true;
        }
    }

    void registerLazySlots(final Set<String> slotKeys) {
        if (slotKeys.isEmpty() || !shouldCaptureLazySlots()) {
            return;
        }
        for (final String key : slotKeys) {
            lazySlotInitializers.add(HostSlotRegistry.registerLazyInitializer(key, this::ensureLazyMaterialized));
        }
        if (!shouldCaptureLazySlots()) {
            clearLazySlotInitializers();
        }
    }

    void ensureLazyMaterialized() {
        if (installed || lazyFailed || closing) {
            return;
        }
        Throwable failureToReport = null;
        synchronized (lock) {
            if (installed || lazyFailed || closing) {
                return;
            }
            try {
                final BridgeLayer created = Objects.requireNonNull(
                        factory.create(contract, context), feature + " bridge factory returned null");
                if (closing) {
                    closeQuietly(created);
                    return;
                }
                bridge = created;
                created.install();
                installed = true;
                clearLazySlotInitializers();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                lazyFailed = true;
                clearLazySlotInitializers();
                final BridgeLayer partial = bridge;
                bridge = null;
                if (partial != null) {
                    closeQuietly(partial);
                }
                failureToReport = failure;
            }
        }
        if (failureToReport != null) {
            lazyFailureHandler.accept(failureToReport);
        }
    }

    void beginClose() {
        closing = true;
        clearLazySlotInitializers();
    }

    void clearLazySlotInitializers() {
        if (lazySlotInitializers.isEmpty()) {
            return;
        }
        final List<AutoCloseable> handles = new ArrayList<>(lazySlotInitializers);
        lazySlotInitializers.clear();
        for (final AutoCloseable handle : handles) {
            closeQuietly(handle);
        }
    }

    void closeIfMaterialized() throws Exception {
        final BridgeLayer toClose;
        synchronized (lock) {
            toClose = bridge;
            bridge = null;
            installed = false;
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    void reset() {
        clearLazySlotInitializers();
        synchronized (lock) {
            bridge = null;
            installed = false;
            lazyMode = false;
            lazyFailed = false;
            closing = false;
        }
    }

    private static void closeQuietly(final AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }
}
