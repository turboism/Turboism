package dev.turboism.sdk.ui.settings;

import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Progress, cancellation, and completion for one settings action. */
public interface SettingsActionHandle {

    /** @return the latest immutable progress snapshot */
    SettingsActionProgress progress();

    /**
     * Registers a listener notified when action progress changes.
     *
     * <p>Implementations that emit push progress updates notify {@code listener} on progress
     * transitions and detach it when the returned {@link Registration} is closed. The default
     * implementation is a no-op so existing pull-only handles remain binary- and
     * source-compatible.</p>
     *
     * @param listener progress consumer notified on updates
     * @return a reversible registration that detaches {@code listener} when closed
     */
    default Registration onProgress(final Consumer<SettingsActionProgress> listener) {
        Objects.requireNonNull(listener, "listener");
        return () -> {};
    }

    /** @return the terminal user-facing result */
    CompletionStage<SettingsActionResult> completion();

    /** @return true only when this call requested cancellation */
    boolean cancel();
}
