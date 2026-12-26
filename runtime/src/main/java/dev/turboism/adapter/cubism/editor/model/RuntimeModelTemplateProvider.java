package dev.turboism.adapter.cubism.editor.model;

import dev.turboism.sdk.cubism.template.ModelTemplateService;

/** Runtime-internal provider exposing the session-bound Model Template service. */
public interface RuntimeModelTemplateProvider {

    /**
     * Returns a stable service view bound to the active Editor session's authoring writer.
     *
     * @return session-bound model template service
     */
    ModelTemplateService modelTemplateService();
}
