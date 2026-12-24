package dev.turboism.adapter.cubism.guide;

import dev.turboism.sdk.cubism.guide.ModelGuideImageService;

/** Runtime-internal provider exposing the session-bound Model Guide Image service. */
public interface RuntimeModelGuideImageProvider {

    /**
     * Returns the session-bound Model Guide Image service.
     *
     * @return session-bound Model Guide Image service
     */
    ModelGuideImageService modelGuideImageService();
}
