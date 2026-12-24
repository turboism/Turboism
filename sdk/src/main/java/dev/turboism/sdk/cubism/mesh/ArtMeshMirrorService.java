package dev.turboism.sdk.cubism.mesh;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;

/** Independent mirror editing for ArtMesh vertices in ordinary modeling mode. */
@CubismEditor(from = "5.0.00")
public interface ArtMeshMirrorService {
    /**
     * Enables this plugin's participation until the returned registration is closed.
     *
     * @return the participate
     */
    Registration participate();
    /**
     * Toggles ArtMesh mirroring without changing Warp Deformer mirror mode.
     *
     * @param enabled the enabled
     */
    void setEnabled(boolean enabled);
    /**
     * Returns whether ArtMesh mirroring is enabled.
     *
     * @return {@code true} if is enabled, otherwise {@code false}
     */
    boolean isEnabled();
    /** Resets axes to the selected meshes' center on their next render. */
    void resetAxis();
    /**
     * Returns whether the native mirror hook is installed.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean nativeMirrorActive();
    /**
     * Returns whether this service has a runtime implementation.
     *
     * @return {@code true} if is available, otherwise {@code false}
     */
    default boolean isAvailable() {
        return true;
    }
    /**
     * Returns the unavailable service sentinel.
     *
     * @return the unavailable
     */
    static ArtMeshMirrorService unavailable() {
        return Unavailable.INSTANCE;
    }
    /** Unavailable service sentinel. */
    enum Unavailable implements ArtMeshMirrorService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration participate() {
            throw failure();
        }

        @Override
        public void setEnabled(boolean enabled) {
            throw failure();
        }

        @Override
        public boolean isEnabled() {
            throw failure();
        }

        @Override
        public void resetAxis() {
            throw failure();
        }

        @Override
        public boolean nativeMirrorActive() {
            throw failure();
        }

        private static UnsupportedOperationException failure() {
            return new UnsupportedOperationException("ArtMesh mirror service is not available");
        }
    }
}
