package dev.turboism.ui.contribution;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.Objects;

/**
 * The one-shot localization ownership that every per-plugin UI registry applies to its contributions.
 *
 * <p>Ownership is decided exactly once per launch. The first of {@link #bind} or
 * {@link #lockWithoutLocalization} wins, and a later call that disagrees is refused, so a label the
 * host already resolved can never be re-resolved against a swapped-in bundle. Repeating the winning
 * call is a no-op, which is what makes a second capability wiring pass harmless.</p>
 *
 * <p>A contribution also locks the binding through {@link #lockForContribution}, so the keys of a
 * published contribution stay pinned to the context that resolved them.</p>
 *
 * <p>The binding holds no host state and never touches a scheduler, so a registry can own one for the
 * life of the plugin scope without ordering constraints.</p>
 */
public final class LocalizationBinding {

    /** The refusal every registry reports when its localization ownership already diverges. */
    private static final String OWNERSHIP_LOCKED = "localization ownership is already locked";

    private PluginLocalization localization;
    private boolean locked;

    /**
     * Binds the localization context of the contributing plugin.
     *
     * @param pluginLocalization the localization context to resolve this plugin's keys against
     * @throws NullPointerException when {@code pluginLocalization} is {@code null}
     * @throws IllegalStateException when this binding is already locked to a different context
     */
    public synchronized void bind(final PluginLocalization pluginLocalization) {
        final PluginLocalization requested = Objects.requireNonNull(pluginLocalization, "pluginLocalization");
        if (!locked) {
            localization = requested;
            locked = true;
            return;
        }
        if (localization != requested) {
            throw new IllegalStateException(OWNERSHIP_LOCKED);
        }
    }

    /**
     * Locks this binding to raw placeholder keys, for a launch without a localization service.
     *
     * @throws IllegalStateException when this binding is already locked to a localization context
     */
    public synchronized void lockWithoutLocalization() {
        if (!locked) {
            locked = true;
            return;
        }
        if (localization != null) {
            throw new IllegalStateException(OWNERSHIP_LOCKED);
        }
    }

    /**
     * Locks this binding and returns the context one contribution resolves its keys against.
     *
     * @return the bound localization context, or {@code null} when this binding locked without one
     */
    public synchronized PluginLocalization lockForContribution() {
        locked = true;
        return localization;
    }
}
