package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.ui.host.EdtDispatch;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Coordinates the three-phase EDT boundary for off-EDT {@code .psd} new-model import: short EDT
 * pre-check, worker-thread PSD preparation, and short EDT commit or native fallback open.
 */
public final class PsdNewModelOpenPhases {

    private PsdNewModelOpenPhases() {}

    /**
     * Prepares parsed PSD data on the calling worker thread.
     *
     * @param <P> prepared PSD payload type
     */
    @FunctionalInterface
    public interface PrepareAction<P> {
        /**
         * Parses PSD data for the resolved host application instance off the Swing EDT.
         *
         * @param app resolved host application instance
         * @return prepared PSD payload, or {@code null} when non-interactive import types are absent
         * @throws Exception if PSD parsing or preparation fails
         */
        P prepare(Object app) throws Exception;
    }

    /**
     * Commits prepared PSD data into a new modeling document on the Swing EDT.
     *
     * @param <P> prepared PSD payload type
     */
    @FunctionalInterface
    public interface CommitAction<P> {
        /**
         * Commits prepared PSD data into a new modeling document on the Swing EDT.
         *
         * @param app verified host application instance
         * @param prepared prepared PSD payload from the off-EDT phase
         * @throws Exception if host import or document open fails
         */
        void commit(Object app, P prepared) throws Exception;
    }

    /**
     * Executes the three-phase {@code .psd} new-model open flow with bounded Swing EDT handoffs.
     *
     * @param <P> prepared off-EDT PSD payload type
     * @param commandId identifier of the invoked editor command
     * @param allowFallbackOpen whether to invoke native fallback open when off-EDT preparation fails
     * @param requireResolvable validates that required host bindings resolve before execution
     * @param appSupplier supplies the active host application instance on the EDT
     * @param usePointAdmitted reports whether the runtime admits the PSD open use point
     * @param prepareOffEdt parses and prepares PSD data on the calling worker thread
     * @param commitOnEdt commits the prepared payload into a new modeling document on the EDT
     * @param fallbackOpenOnEdt invokes native host open on the EDT when fallback is permitted
     * @return command result describing completion, rejection, invalid state, or failure
     */
    public static <P> EditorCommandResult execute(
            final String commandId,
            final boolean allowFallbackOpen,
            final Runnable requireResolvable,
            final Supplier<Object> appSupplier,
            final BooleanSupplier usePointAdmitted,
            final PrepareAction<P> prepareOffEdt,
            final CommitAction<P> commitOnEdt,
            final Consumer<Object> fallbackOpenOnEdt) {
        // Phase 1: short EDT pre-check resolving the host app instance and use-point admission.
        final PreCheck preCheck = EdtDispatch.call("Cubism PSD open pre-check", () -> {
            requireResolvable.run();
            final Object app = appSupplier.get();
            if (app == null) {
                return new PreCheck(new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId), null);
            }
            if (!usePointAdmitted.getAsBoolean()) {
                return new PreCheck(new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId), null);
            }
            return new PreCheck(null, app);
        });
        if (preCheck.failure() != null) {
            return preCheck.failure();
        }
        final Object app = preCheck.app();

        // Phase 2: off-EDT PSD parsing, layered-image construction, and preview ratio calculation.
        final P prepared;
        try {
            prepared = prepareOffEdt.prepare(app);
        } catch (Exception failure) {
            throw new IllegalStateException("Non-interactive PSD import failed", failure);
        }
        if (prepared == null) {
            if (!allowFallbackOpen) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
            }
            return EdtDispatch.call("Cubism open model fallback", () -> {
                final Object currentApp = appSupplier.get();
                if (currentApp == null || currentApp != app) {
                    return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
                }
                fallbackOpenOnEdt.accept(currentApp);
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
            });
        }

        // Phase 3: short EDT re-verification and model creation/import/open/palette-refresh commit.
        return EdtDispatch.call("Cubism PSD open commit", () -> {
            final Object currentApp = appSupplier.get();
            if (currentApp == null || currentApp != app) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            try {
                commitOnEdt.commit(currentApp, prepared);
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
            } catch (Exception failure) {
                throw new IllegalStateException("Non-interactive PSD import failed", failure);
            }
        });
    }

    private record PreCheck(EditorCommandResult failure, Object app) {}
}
