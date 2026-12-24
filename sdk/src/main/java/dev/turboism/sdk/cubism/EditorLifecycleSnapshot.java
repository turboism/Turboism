package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.time.Instant;
import java.util.Objects;

/**
 * Runtime-visible editor lifecycle state.
 *
 * @param hostVersion the host version
 * @param observedAt the observed at
 */
@CubismEditor
public record EditorLifecycleSnapshot(String hostVersion, Instant observedAt) {
    /**
     * Creates a new {@code EditorLifecycleSnapshot} instance.
     *
     * @param hostVersion the host version
     * @param observedAt the observed at
     */
    public EditorLifecycleSnapshot {
        hostVersion = Objects.requireNonNull(hostVersion, "hostVersion");
        observedAt = Objects.requireNonNull(observedAt, "observedAt");
        if (hostVersion.isBlank()) throw new IllegalArgumentException("hostVersion must not be blank");
    }
}
