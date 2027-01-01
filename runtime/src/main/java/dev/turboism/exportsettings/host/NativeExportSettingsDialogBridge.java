package dev.turboism.exportsettings.host;

import dev.turboism.adapter.cubism.profile.CubismExportHostProfile;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Loader-neutral bridge from transformed Export Settings dialog bytecode to runtime policy.
 *
 * <p>Transformed host bytecode sees only JDK functional interfaces, {@link System} properties,
 * and {@code Object} arguments. Runtime callback ownership stays on the parent loader and is
 * removed only after the bootstrap installer has restored transformed host classes.</p>
 */
public final class NativeExportSettingsDialogBridge {

    /** Property key publishing the content-attach callback; host bytecode reads it by name. */
    public static final String ATTACH_KEY = CubismExportHostProfile.DIALOG_ATTACH_KEY;

    /** Property key publishing the dialog-cancel callback; host bytecode reads it by name. */
    public static final String CANCEL_KEY = CubismExportHostProfile.DIALOG_CANCEL_KEY;

    /** Property key publishing the export-decision callback; host bytecode reads it by name. */
    public static final String DECIDE_KEY = CubismExportHostProfile.DIALOG_DECIDE_KEY;

    /** Property key publishing the picked-file redirect callback; host bytecode reads it by name. */
    public static final String REDIRECT_KEY = CubismExportHostProfile.CHOOSER_REDIRECT_KEY;

    /** Property key publishing the native export settlement callback; host bytecode reads it by name. */
    public static final String SETTLE_KEY = CubismExportHostProfile.EXPORT_SETTLE_KEY;

    private static final AtomicReference<Handler> HANDLER = new AtomicReference<>();

    private NativeExportSettingsDialogBridge() {}

    /**
     * Installs one handler and publishes the loader-neutral JDK callbacks.
     *
     * @param handler the handler
     * @return the install
     */
    public static Registration install(final Handler handler) {
        final Handler requested = Objects.requireNonNull(handler, "handler");
        if (!HANDLER.compareAndSet(null, requested)) {
            throw new IllegalStateException("export settings dialog bridge is already installed");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        final BiFunction<Object, Object, Object> attachCallback =
                (owner, container) -> dispatchAttach(owner, container);
        final Consumer<Object> cancelCallback = NativeExportSettingsDialogBridge::dispatchCancel;
        final Function<Object, Object> decideCallback = NativeExportSettingsDialogBridge::dispatchDecide;
        final Function<Object, Object> redirectCallback = NativeExportSettingsDialogBridge::dispatchRedirect;
        final BiConsumer<Object, Object> settleCallback = NativeExportSettingsDialogBridge::dispatchSettle;
        try {
            synchronized (properties) {
                for (String key : new String[] {ATTACH_KEY, CANCEL_KEY, DECIDE_KEY, REDIRECT_KEY, SETTLE_KEY}) {
                    if (properties.containsKey(key)) {
                        throw new IllegalStateException(
                                "export settings dialog callback property is already installed");
                    }
                }
                HostSlotRegistry.put(properties, ATTACH_KEY, attachCallback);
                HostSlotRegistry.put(properties, CANCEL_KEY, cancelCallback);
                HostSlotRegistry.put(properties, DECIDE_KEY, decideCallback);
                HostSlotRegistry.put(properties, REDIRECT_KEY, redirectCallback);
                HostSlotRegistry.put(properties, SETTLE_KEY, settleCallback);
            }
        } catch (RuntimeException | Error failure) {
            HANDLER.compareAndSet(requested, null);
            synchronized (properties) {
                HostSlotRegistry.remove(properties, ATTACH_KEY, attachCallback);
                HostSlotRegistry.remove(properties, CANCEL_KEY, cancelCallback);
                HostSlotRegistry.remove(properties, DECIDE_KEY, decideCallback);
                HostSlotRegistry.remove(properties, REDIRECT_KEY, redirectCallback);
                HostSlotRegistry.remove(properties, SETTLE_KEY, settleCallback);
            }
            throw failure;
        }

        return new Registration() {
            private final AtomicBoolean closed = new AtomicBoolean();

            @Override
            public void close() {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                synchronized (properties) {
                    HostSlotRegistry.remove(properties, ATTACH_KEY, attachCallback);
                    HostSlotRegistry.remove(properties, CANCEL_KEY, cancelCallback);
                    HostSlotRegistry.remove(properties, DECIDE_KEY, decideCallback);
                    HostSlotRegistry.remove(properties, REDIRECT_KEY, redirectCallback);
                    HostSlotRegistry.remove(properties, SETTLE_KEY, settleCallback);
                }
                HANDLER.compareAndSet(requested, null);
            }
        };
    }

    /** Fail-open attach dispatch. */
    private static Object dispatchAttach(final Object owner, final Object container) {
        final Handler handler = HANDLER.get();
        if (handler == null || owner == null) {
            return null;
        }
        try {
            return handler.attach(owner, container);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    /** Cancel cleanup dispatch; no plugin callback may be reached from this path. */
    private static void dispatchCancel(final Object owner) {
        final Handler handler = HANDLER.get();
        if (handler == null || owner == null) {
            return;
        }
        try {
            handler.cancel(owner);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Native cancel must remain fail-open.
        }
    }

    /** Fail-closed confirmation dispatch. */
    private static Object dispatchDecide(final Object owner) {
        final Handler handler = HANDLER.get();
        if (handler == null) {
            return Boolean.FALSE;
        }
        try {
            final Boolean decision = handler.decide(owner);
            return decision == null ? Boolean.FALSE : decision;
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return Boolean.FALSE;
        }
    }

    /**
     * Chooser-result dispatch for the exporter's file picks.
     *
     * <p>With no handler installed the picked value passes through untouched, keeping every
     * native export byte-identical. A present handler may substitute a staging destination
     * (armed protected-export sessions) or return {@code null} to cancel the export exactly
     * like a dismissed chooser. A throwing handler fails closed to {@code null} so a broken
     * redirect can never leak output to the user's real destination.</p>
     */
    private static Object dispatchRedirect(final Object picked) {
        final Handler handler = HANDLER.get();
        if (handler == null) {
            return picked;
        }
        try {
            return handler.redirectChooser(picked);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    /** Fail-open native export settlement dispatch. */
    private static void dispatchSettle(final Object succeeded, final Object failure) {
        final Handler handler = HANDLER.get();
        if (handler == null) {
            return;
        }
        try {
            final Boolean outcome = succeeded instanceof Boolean value ? value : null;
            final Throwable throwable = failure instanceof Throwable error ? error : null;
            handler.settleNativeExport(outcome, throwable);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Native export settlement must never alter the host export outcome.
        }
    }

    /** Runtime policy entry called from transformed host bytecode. */
    @FunctionalInterface
    public interface Handler {
        /**
         * Materializes the contributed options; returns {@code null} for native continuation.
         *
         * @param owner the owner
         * @param container the container
         * @return the attach
         */
        Object attach(Object owner, Object container);

        /**
         * Removes dialog-scoped state without invoking plugin callbacks.
         *
         * @param owner the owner
         */
        default void cancel(final Object owner) {}

        /**
         * Returns whether native continuation is allowed; default is native continuation.
         *
         * @param owner the owner
         * @return {@code true} if decide succeeds
         */
        default Boolean decide(final Object owner) {
            return Boolean.TRUE;
        }

        /**
         * Rewrites a native chooser pick; default passes the pick through unchanged.
         *
         * @param picked the picked
         * @return the redirect chooser
         */
        default Object redirectChooser(final Object picked) {
            return picked;
        }

        /**
         * Settles a permitted native embedded-model export after host execution finishes or aborts.
         *
         * @param succeeded native continuation outcome ({@code true} for success, {@code false} for failure/cancel,
         *     or {@code null} when the entry method returned before reaching a continuation)
         * @param failure uncaught host exception when the exporter threw, or {@code null} otherwise
         */
        default void settleNativeExport(final Boolean succeeded, final Throwable failure) {}
    }
}
