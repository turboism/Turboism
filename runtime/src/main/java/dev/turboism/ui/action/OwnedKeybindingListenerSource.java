package dev.turboism.ui.action;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.sdk.plugin.Registration;

/**
 * Optional runtime capability implemented by {@link dev.turboism.internal.core.KeybindingService}
 * authorities that route shortcut-change listeners through a plugin generation's
 * {@link PluginEventOwnerKey}.
 */
@FunctionalInterface
public interface OwnedKeybindingListenerSource {

    /**
     * Registers a shortcut-change listener attributed to {@code owner}.
     *
     * @param owner active or staged plugin generation key owning the subscription
     * @param listener callback invoked when keybindings change
     * @return registration handle that detaches the listener when closed
     */
    Registration listen(PluginEventOwnerKey owner, Runnable listener);
}
