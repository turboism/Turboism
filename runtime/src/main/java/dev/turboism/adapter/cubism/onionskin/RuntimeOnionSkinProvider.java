package dev.turboism.adapter.cubism.onionskin;

import dev.turboism.sdk.cubism.onionskin.OnionSkinService;

/** Runtime-internal provider exposing the session-bound Onion Skin service. */
public interface RuntimeOnionSkinProvider {

    /**
     * Returns the session-bound Onion Skin service.
     *
     * @return session-bound Onion Skin service
     */
    OnionSkinService onionSkinService();
}
