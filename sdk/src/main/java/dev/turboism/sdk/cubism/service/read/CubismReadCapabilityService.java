package dev.turboism.sdk.cubism.service.read;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.ActiveReadProjections;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.PsdDocumentSnapshot;
import dev.turboism.sdk.cubism.RenderStatusSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.TextureAtlasSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import java.util.List;
import java.util.Optional;

/**
 * Cubism-facing read service for SDK-only plugins.
 *
 * <p>This service groups typed model and Editor read families used by plugins. Implementations must return immutable SDK DTOs and must not
 * expose raw host objects, Swing/AWT handles, adapter classes, or hook state.</p>
 */
@CubismEditor
public interface CubismReadCapabilityService {

    /**
     * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-project read.
     * @return an optional active project
     */
    @Deprecated(since = "0.42.0")
    Optional<ProjectSnapshot> activeProject();

    /**
     * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-document read.
     * @return an optional active document
     */
    @Deprecated(since = "0.42.0")
    Optional<DocumentSnapshot> activeDocument();

    /**
     * Returns active canvas overlay hints for the focused document.
     *
     * @return the active canvas hints
     */
    default List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        return List.of();
    }

    /**
     * Model owned by the active MODEL document only.
     *
     * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-model read.
     * @return an optional active model
     */
    @Deprecated(since = "0.42.0")
    Optional<ModelSnapshot> activeModel();

    /**
     * Animation file owning the active ANIMATION_SCENE document.
     *
     * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-animation projection.
     * @return an optional active animation
     */
    @Deprecated(since = "0.42.0")
    default Optional<AnimationSnapshot> activeAnimation() {
        return ActiveReadProjections.animationOf(activeDocument());
    }

    /**
     * Active layered image/PSD document, when applicable.
     *
     * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-image-document projection.
     * @return an optional active image document
     */
    @Deprecated(since = "0.42.0")
    default Optional<DocumentSnapshot> activeImageDocument() {
        return ActiveReadProjections.imageDocumentOf(activeDocument());
    }

    /**
     * Project entry owning the active document.
     *
     * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-project-content projection.
     * @return an optional active project content
     */
    @Deprecated(since = "0.42.0")
    default Optional<ProjectContentSnapshot> activeProjectContent() {
        return ActiveReadProjections.projectContentOf(activeProject(), activeDocument());
    }

    /**
     * Returns a snapshot of the Editor's current selection.
     *
     * @return the selection
     */
    SelectionSnapshot selection();

    /**
     * Returns snapshots of the active model's parameters, in stable model order.
     *
     * @return the parameters
     */
    List<ParameterSnapshot> parameters();

    /**
     * Returns snapshots of the active model's objects, in stable model order.
     *
     * @return the model objects
     */
    List<ModelObjectSnapshot> modelObjects();

    /**
     * Returns snapshots of the active model's ArtMeshes, in stable model order.
     *
     * @return the meshes
     */
    List<ArtMeshSnapshot> meshes();

    /**
     * Returns snapshots of the active model's Deformers, in stable model order.
     *
     * @return the deformers
     */
    List<DeformerSnapshot> deformers();

    /**
     * Returns snapshots of the project's layered image (PSD) documents.
     *
     * @return the PSD documents
     */
    List<PsdDocumentSnapshot> psdDocuments();

    /**
     * Returns snapshots of the active model's clip masks.
     *
     * @return the clip masks
     */
    List<ClipMaskSnapshot> clipMasks();

    /**
     * Returns snapshots of the model's texture atlases.
     *
     * @return the texture atlases
     */
    List<TextureAtlasSnapshot> textureAtlases();

    /**
     * Returns the current render status, or empty when no render state is reported.
     *
     * @return an optional render status
     */
    Optional<RenderStatusSnapshot> renderStatus();

    /**
     * Returns the active workspace layout snapshot, or empty when none is open.
     *
     * @return an optional workspace
     */
    Optional<WorkspaceSnapshot> workspace();

    /**
     * Returns the current theme status, or empty when the host does not report one.
     *
     * @return an optional theme status
     */
    Optional<ThemeStatusSnapshot> themeStatus();

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static CubismReadCapabilityService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements CubismReadCapabilityService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        /**
         * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-project read.
         */
        @Deprecated(since = "0.42.0")
        @Override
        public Optional<ProjectSnapshot> activeProject() {
            throw unavailable();
        }

        /**
         * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-document read.
         */
        @Deprecated(since = "0.42.0")
        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            throw unavailable();
        }

        /**
         * @deprecated use {@link dev.turboism.sdk.plugin.PluginContext#cubism() PluginContext.cubism()} and its {@link CubismFacade} active-model read.
         */
        @Deprecated(since = "0.42.0")
        @Override
        public Optional<ModelSnapshot> activeModel() {
            throw unavailable();
        }

        @Override
        public SelectionSnapshot selection() {
            throw unavailable();
        }

        @Override
        public List<ParameterSnapshot> parameters() {
            throw unavailable();
        }

        @Override
        public List<ModelObjectSnapshot> modelObjects() {
            throw unavailable();
        }

        @Override
        public List<ArtMeshSnapshot> meshes() {
            throw unavailable();
        }

        @Override
        public List<DeformerSnapshot> deformers() {
            throw unavailable();
        }

        @Override
        public List<PsdDocumentSnapshot> psdDocuments() {
            throw unavailable();
        }

        @Override
        public List<ClipMaskSnapshot> clipMasks() {
            throw unavailable();
        }

        @Override
        public List<TextureAtlasSnapshot> textureAtlases() {
            throw unavailable();
        }

        @Override
        public Optional<RenderStatusSnapshot> renderStatus() {
            throw unavailable();
        }

        @Override
        public Optional<WorkspaceSnapshot> workspace() {
            throw unavailable();
        }

        @Override
        public Optional<ThemeStatusSnapshot> themeStatus() {
            throw unavailable();
        }

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("cubismRead service is not available");
        }
    }
}
