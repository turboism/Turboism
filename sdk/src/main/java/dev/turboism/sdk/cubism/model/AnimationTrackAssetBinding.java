package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Objects;

/**
 * Typed asset binding payload for timeline tracks created or updated via
 * {@link AnimationScene#addTrack(AnimationTrackKind, String, AnimationTrackAssetBinding)},
 * {@link AnimationTrack#addChildTrack(AnimationTrackKind, String, AnimationTrackAssetBinding)}, or
 * {@link AnimationTrack#bindAsset(AnimationTrackAssetBinding)}.
 *
 * <p>File-backed bindings require an active {@link UserFileMode#READ} {@link UserFileHandle}
 * grant rather than raw filesystem paths.</p>
 */
@CubismEditor
public sealed interface AnimationTrackAssetBinding
        permits AnimationTrackAssetBinding.FileAsset,
                AnimationTrackAssetBinding.TextAsset,
                AnimationTrackAssetBinding.SceneReference {

    /**
     * File-backed asset binding for {@link AnimationTrackKind#SOUND},
     * {@link AnimationTrackKind#IMAGE}, {@link AnimationTrackKind#GUIDE_IMAGE},
     * {@link AnimationTrackKind#LIVE2D_MODEL}, and {@link AnimationTrackKind#MOC3} tracks.
     *
     * @param file active {@link UserFileMode#READ} file grant
     */
    @CubismEditor
    record FileAsset(UserFileHandle file) implements AnimationTrackAssetBinding {
        /**
         * Validates that the file grant is non-null, active, and has READ mode.
         *
         * @param file active READ file grant
         */
        public FileAsset {
            file = Objects.requireNonNull(file, "file");
            if (file.state() != UserFileHandleState.ACTIVE) {
                throw new IllegalArgumentException("file grant must be active");
            }
            if (file.mode() != UserFileMode.READ) {
                throw new IllegalArgumentException("file grant must have READ mode");
            }
        }
    }

    /**
     * Text payload binding for {@link AnimationTrackKind#TEXT} tracks.
     *
     * @param text text content to assign to the text layer (non-null)
     */
    @CubismEditor
    record TextAsset(String text) implements AnimationTrackAssetBinding {
        /**
         * Validates that the text content is non-null.
         *
         * @param text non-null text content
         */
        public TextAsset {
            text = Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Scene reference binding for {@link AnimationTrackKind#SCENE} tracks.
     *
     * @param sceneGuid non-blank GUID of the target {@link AnimationScene} in the same animation
     *     document
     */
    @CubismEditor
    record SceneReference(String sceneGuid) implements AnimationTrackAssetBinding {
        /**
         * Validates that the target scene GUID is non-blank.
         *
         * @param sceneGuid non-blank target scene GUID
         */
        public SceneReference {
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
        }
    }

    /**
     * Creates a file-backed asset binding from an active READ grant.
     *
     * @param file active {@link UserFileMode#READ} file grant
     * @return file-backed asset binding
     */
    static FileAsset ofFile(final UserFileHandle file) {
        return new FileAsset(file);
    }

    /**
     * Creates a text content binding for a text track.
     *
     * @param text non-null text content
     * @return text asset binding
     */
    static TextAsset ofText(final String text) {
        return new TextAsset(text);
    }

    /**
     * Creates a scene reference binding for a nested scene track.
     *
     * @param sceneGuid non-blank target scene GUID
     * @return scene reference binding
     */
    static SceneReference ofScene(final String sceneGuid) {
        return new SceneReference(sceneGuid);
    }
}
