package dev.turboism.sdk.permission;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The canonical string identifiers for every permission the runtime recognises.
 *
 * <p>Plugins declare these ids in their manifests and the runtime matches grants against
 * them by exact string equality, so referencing these constants rather than literals keeps
 * declaration and enforcement in step. The constants are a typed view of {@link Vocabulary},
 * the resource the buildSrc plugin permission audit reads too, and {@code PermissionIdsContractTest}
 * fails when the two disagree. Not instantiable.
 */
public final class PermissionIds {

    /** Constant for turboism action register. */
    public static final String TURBOISM_ACTION_REGISTER = "turboism.action.register";
    /** Constant for turboism action invoke. */
    public static final String TURBOISM_ACTION_INVOKE = "turboism.action.invoke";
    /** Constant for turboism UI menu contribute. */
    public static final String TURBOISM_UI_MENU_CONTRIBUTE = "turboism.ui.menu.contribute";
    /** Constant for turboism UI toolbar contribute. */
    public static final String TURBOISM_UI_TOOLBAR_CONTRIBUTE = "turboism.ui.toolbar.contribute";
    /** Constant for turboism UI toolbar main contribute. */
    public static final String TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE = "turboism.ui.toolbar.main.contribute";
    /** Constant for turboism UI toolbar palette contribute. */
    public static final String TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE = "turboism.ui.toolbar.palette.contribute";
    /** Constant for turboism UI toolbar mesh contribute. */
    public static final String TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE = "turboism.ui.toolbar.mesh.contribute";
    /** Constant for turboism UI context menu contribute. */
    public static final String TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE = "turboism.ui.context-menu.contribute";
    /** Constant for turboism UI context source read. */
    public static final String TURBOISM_UI_CONTEXT_SOURCE_READ = "turboism.ui.context-source.read";
    /** Constant for turboism UI overlay contribute. */
    public static final String TURBOISM_UI_OVERLAY_CONTRIBUTE = "turboism.ui.overlay.contribute";
    /** Constant for turboism UI viewport read. */
    public static final String TURBOISM_UI_VIEWPORT_READ = "turboism.ui.viewport.read";
    /** Constant for turboism UI dialog contribute. */
    public static final String TURBOISM_UI_DIALOG_CONTRIBUTE = "turboism.ui.dialog.contribute";
    /** Constant for turboism UI dialog automate. */
    public static final String TURBOISM_UI_DIALOG_AUTOMATE = "turboism.ui.dialog.automate";
    /** Constant for turboism UI panel contribute. */
    public static final String TURBOISM_UI_PANEL_CONTRIBUTE = "turboism.ui.panel.contribute";
    /** Constant for turboism UI settings contribute. */
    public static final String TURBOISM_UI_SETTINGS_CONTRIBUTE = "turboism.ui.settings.contribute";
    /** Constant for turboism UI file chooser request. */
    public static final String TURBOISM_UI_FILE_CHOOSER_REQUEST = "turboism.ui.file-chooser.request";
    /** Constant for turboism UI status notify. */
    public static final String TURBOISM_UI_STATUS_NOTIFY = "turboism.ui.status.notify";
    /** Constant for turboism UI canvas hint. */
    public static final String TURBOISM_UI_CANVAS_HINT = "turboism.ui.canvas.hint";
    /** Constant for turboism UI appearance modify. */
    public static final String TURBOISM_UI_APPEARANCE_MODIFY = "turboism.ui.appearance.modify";
    /** Constant for turboism UI appearance observe. */
    public static final String TURBOISM_UI_APPEARANCE_OBSERVE = "turboism.ui.appearance.observe";
    /** Constant for turboism UI workspace modify. */
    public static final String TURBOISM_UI_WORKSPACE_MODIFY = "turboism.ui.workspace.modify";
    /** Constant for turboism UI workspace observe. */
    public static final String TURBOISM_UI_WORKSPACE_OBSERVE = "turboism.ui.workspace.observe";
    /** Constant for turboism UI workspace intercept. */
    public static final String TURBOISM_UI_WORKSPACE_INTERCEPT = "turboism.ui.workspace.intercept";
    /** Constant for turboism config plugin read. */
    public static final String TURBOISM_CONFIG_PLUGIN_READ = "turboism.config.plugin.read";
    /** Constant for turboism config plugin write. */
    public static final String TURBOISM_CONFIG_PLUGIN_WRITE = "turboism.config.plugin.write";
    /** Constant for turboism cubism project read. */
    public static final String TURBOISM_CUBISM_PROJECT_READ = "turboism.cubism.project.read";
    /** Constant for turboism cubism project intercept. */
    public static final String TURBOISM_CUBISM_PROJECT_INTERCEPT = "turboism.cubism.project.intercept";
    /** Constant for turboism cubism editor intercept. */
    public static final String TURBOISM_CUBISM_EDITOR_INTERCEPT = "turboism.cubism.editor.intercept";
    /** Constant for turboism cubism model read. */
    public static final String TURBOISM_CUBISM_MODEL_READ = "turboism.cubism.model.read";
    /** Constant for turboism cubism model write. */
    public static final String TURBOISM_CUBISM_MODEL_WRITE = "turboism.cubism.model.write";
    /** Constant for turboism cubism edit. */
    public static final String TURBOISM_CUBISM_EDIT = "turboism.cubism.edit";
    /** Constant for turboism cubism parameter read. */
    public static final String TURBOISM_CUBISM_PARAMETER_READ = "turboism.cubism.parameter.read";
    /** Constant for turboism cubism mesh read. */
    public static final String TURBOISM_CUBISM_MESH_READ = "turboism.cubism.mesh.read";
    /** Constant for turboism cubism mesh automesh contribute. */
    public static final String TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE = "turboism.cubism.mesh.automesh.contribute";
    /** Constant for turboism cubism model observe. */
    public static final String TURBOISM_CUBISM_MODEL_OBSERVE = "turboism.cubism.model.observe";
    /** Constant for turboism cubism model intercept. */
    public static final String TURBOISM_CUBISM_MODEL_INTERCEPT = "turboism.cubism.model.intercept";
    /** Constant for turboism cubism history intercept. */
    public static final String TURBOISM_CUBISM_HISTORY_INTERCEPT = "turboism.cubism.history.intercept";
    /** Constant for turboism cubism clipboard intercept. */
    public static final String TURBOISM_CUBISM_CLIPBOARD_INTERCEPT = "turboism.cubism.clipboard.intercept";
    /** Constant for turboism cubism texture-atlas intercept. */
    public static final String TURBOISM_CUBISM_TEXTURE_ATLAS_INTERCEPT = "turboism.cubism.texture-atlas.intercept";
    /** Constant for turboism cubism model-image intercept. */
    public static final String TURBOISM_CUBISM_MODEL_IMAGE_INTERCEPT = "turboism.cubism.model-image.intercept";
    /** Constant for turboism cubism edit-session intercept. */
    public static final String TURBOISM_CUBISM_EDIT_SESSION_INTERCEPT = "turboism.cubism.edit-session.intercept";
    /** Constant for turboism cubism temporary-deform intercept. */
    public static final String TURBOISM_CUBISM_TEMPORARY_DEFORM_INTERCEPT =
            "turboism.cubism.temporary-deform.intercept";
    /** Constant for turboism cubism model-object intercept. */
    public static final String TURBOISM_CUBISM_MODEL_OBJECT_INTERCEPT = "turboism.cubism.model-object.intercept";
    /** Constant for turboism cubism authoring-transaction intercept. */
    public static final String TURBOISM_CUBISM_AUTHORING_TRANSACTION_INTERCEPT =
            "turboism.cubism.authoring-transaction.intercept";
    /** Constant for turboism cubism physics-settings intercept. */
    public static final String TURBOISM_CUBISM_PHYSICS_SETTINGS_INTERCEPT =
            "turboism.cubism.physics-settings.intercept";
    /** Constant for turboism cubism physics-simulator intercept. */
    public static final String TURBOISM_CUBISM_PHYSICS_SIMULATOR_INTERCEPT =
            "turboism.cubism.physics-simulator.intercept";
    /** Constant for turboism cubism physics-bake intercept. */
    public static final String TURBOISM_CUBISM_PHYSICS_BAKE_INTERCEPT = "turboism.cubism.physics-bake.intercept";
    /** Constant for turboism cubism model-template intercept. */
    public static final String TURBOISM_CUBISM_MODEL_TEMPLATE_INTERCEPT = "turboism.cubism.model-template.intercept";
    /** Constant for turboism cubism mesh-edit intercept. */
    public static final String TURBOISM_CUBISM_MESH_EDIT_INTERCEPT = "turboism.cubism.mesh-edit.intercept";
    /** Constant for turboism cubism psd-replace intercept. */
    public static final String TURBOISM_CUBISM_PSD_REPLACE_INTERCEPT = "turboism.cubism.psd-replace.intercept";
    /** Constant for turboism cubism animation-resource intercept. */
    public static final String TURBOISM_CUBISM_ANIMATION_RESOURCE_INTERCEPT =
            "turboism.cubism.animation-resource.intercept";
    /** Constant for turboism cubism parameter-structure intercept. */
    public static final String TURBOISM_CUBISM_PARAMETER_STRUCTURE_INTERCEPT =
            "turboism.cubism.parameter-structure.intercept";
    /** Constant for turboism cubism parameter-controller intercept. */
    public static final String TURBOISM_CUBISM_PARAMETER_CONTROLLER_INTERCEPT =
            "turboism.cubism.parameter-controller.intercept";
    /** Constant for turboism cubism OW viewer intercept. */
    public static final String TURBOISM_CUBISM_OW_VIEWER_INTERCEPT = "turboism.cubism.ow-viewer.intercept";
    /** Constant for turboism cubism backup observe. */
    public static final String TURBOISM_CUBISM_BACKUP_OBSERVE = "turboism.cubism.backup.observe";
    /** Constant for turboism cubism backup intercept. */
    public static final String TURBOISM_CUBISM_BACKUP_INTERCEPT = "turboism.cubism.backup.intercept";
    /** Constant for turboism cubism export observe. */
    public static final String TURBOISM_CUBISM_EXPORT_OBSERVE = "turboism.cubism.export.observe";
    /** Constant for turboism cubism export intercept. */
    public static final String TURBOISM_CUBISM_EXPORT_INTERCEPT = "turboism.cubism.export.intercept";
    /** Constant for turboism cubism import observe. */
    public static final String TURBOISM_CUBISM_IMPORT_OBSERVE = "turboism.cubism.import.observe";
    /** Constant for turboism cubism import intercept. */
    public static final String TURBOISM_CUBISM_IMPORT_INTERCEPT = "turboism.cubism.import.intercept";
    /** Constant for turboism cubism selection observe. */
    public static final String TURBOISM_CUBISM_SELECTION_OBSERVE = "turboism.cubism.selection.observe";
    /** Constant for turboism UI scene table observe. */
    public static final String TURBOISM_UI_SCENE_TABLE_OBSERVE = "turboism.ui.scene-table.observe";
    /** Constant for turboism cubism log observe. */
    public static final String TURBOISM_CUBISM_LOG_OBSERVE = "turboism.cubism.log.observe";
    /** Constant for turboism performance sample observe. */
    public static final String TURBOISM_PERFORMANCE_SAMPLE_OBSERVE = "turboism.performance.sample.observe";
    /** Constant for turboism action invocation observe. */
    public static final String TURBOISM_ACTION_INVOCATION_OBSERVE = "turboism.action.invocation.observe";
    /** Constant for turboism action invocation intercept. */
    public static final String TURBOISM_ACTION_INVOCATION_INTERCEPT = "turboism.action.invocation.intercept";
    /** Constant for turboism plugin lifecycle observe. */
    public static final String TURBOISM_PLUGIN_LIFECYCLE_OBSERVE = "turboism.plugin.lifecycle.observe";
    /** Constant for turboism plugin catalog read. */
    public static final String TURBOISM_PLUGIN_CATALOG_READ = "turboism.plugin.catalog.read";
    /** Constant for turboism plugin package inspect. */
    public static final String TURBOISM_PLUGIN_PACKAGE_INSPECT = "turboism.plugin.package.inspect";
    /** Constant for turboism plugin dev reload. */
    public static final String TURBOISM_PLUGIN_DEV_RELOAD = "turboism.plugin.dev.reload";
    /** Constant for turboism cubism recent file read. */
    public static final String TURBOISM_CUBISM_RECENT_FILE_READ = "turboism.cubism.recent-file.read";
    /** Constant for turboism UI recent preview contribute. */
    public static final String TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE = "turboism.ui.recent-preview.contribute";
    /** Constant for turboism UI recent preview manage. */
    public static final String TURBOISM_UI_RECENT_PREVIEW_MANAGE = "turboism.ui.recent-preview.manage";
    /** Constant for turboism event publish. */
    public static final String TURBOISM_EVENT_PUBLISH = "turboism.event.publish";
    /** Constant for turboism event subscribe. */
    public static final String TURBOISM_EVENT_SUBSCRIBE = "turboism.event.subscribe";
    /** Constant for turboism file read. */
    public static final String TURBOISM_FILE_READ = "turboism.file.read";
    /** Constant for turboism file write. */
    public static final String TURBOISM_FILE_WRITE = "turboism.file.write";
    /** Constant for turboism performance stats read. */
    public static final String TURBOISM_PERFORMANCE_STATS_READ = "turboism.performance.stats.read";
    /** Constant for turboism host unsafe. */
    public static final String TURBOISM_HOST_UNSAFE = "turboism.host.unsafe";
    /** Constant for turboism network. */
    public static final String TURBOISM_NETWORK = "turboism.network.fetch";
    /** Constant for turboism cubism external-app-link intercept. */
    public static final String TURBOISM_CUBISM_EXTERNAL_APP_LINK_INTERCEPT =
            "turboism.cubism.external-app-link.intercept";
    /** Constant for turboism cubism shape-copy-paste intercept. */
    public static final String TURBOISM_CUBISM_SHAPE_COPY_PASTE_INTERCEPT =
            "turboism.cubism.shape-copy-paste.intercept";
    /** Constant for turboism cubism animation-parameter-bookmark intercept. */
    public static final String TURBOISM_CUBISM_ANIMATION_PARAMETER_BOOKMARK_INTERCEPT =
            "turboism.cubism.animation-parameter-bookmark.intercept";
    /** Constant for turboism cubism mirror-relation intercept. */
    public static final String TURBOISM_CUBISM_MIRROR_RELATION_INTERCEPT = "turboism.cubism.mirror-relation.intercept";
    /** Constant for turboism cubism deform-brush intercept. */
    public static final String TURBOISM_CUBISM_DEFORM_BRUSH_INTERCEPT = "turboism.cubism.deform-brush.intercept";
    /** Constant for turboism cubism modeling-guide intercept. */
    public static final String TURBOISM_CUBISM_MODELING_GUIDE_INTERCEPT = "turboism.cubism.modeling-guide.intercept";
    /** Constant for turboism cubism art-mesh-mirror intercept. */
    public static final String TURBOISM_CUBISM_ART_MESH_MIRROR_INTERCEPT = "turboism.cubism.art-mesh-mirror.intercept";
    /** Constant for turboism cubism temp-snapshot intercept. */
    public static final String TURBOISM_CUBISM_TEMP_SNAPSHOT_INTERCEPT = "turboism.cubism.temp-snapshot.intercept";
    /** Constant for turboism cubism modeling-solo intercept. */
    public static final String TURBOISM_CUBISM_MODELING_SOLO_INTERCEPT = "turboism.cubism.modeling-solo.intercept";
    /** Constant for turboism cubism modeling-command intercept. */
    public static final String TURBOISM_CUBISM_MODELING_COMMAND_INTERCEPT =
            "turboism.cubism.modeling-command.intercept";
    /** Constant for turboism process. */
    public static final String TURBOISM_PROCESS = "turboism.process.run";
    /** Constant for turboism MCP connection read. */
    public static final String TURBOISM_MCP_CONNECTION_READ = "turboism.mcp.connection.read";
    /** Constant for turboism MCP connection publish. */
    public static final String TURBOISM_MCP_CONNECTION_PUBLISH = "turboism.mcp.connection.publish";
    /** Constant for turboism cubism archive extension read. */
    public static final String TURBOISM_CUBISM_ARCHIVE_READ = "turboism.cubism.archive.read";
    /** Constant for turboism cubism archive extension write. */
    public static final String TURBOISM_CUBISM_ARCHIVE_WRITE = "turboism.cubism.archive.write";
    /** Constant for turboism cubism archive lifecycle intercept. */
    public static final String TURBOISM_CUBISM_ARCHIVE_INTERCEPT = "turboism.cubism.archive.intercept";
    /** Constant for turboism cubism deform-path intercept. */
    public static final String TURBOISM_CUBISM_DEFORM_PATH_INTERCEPT = "turboism.cubism.deform-path.intercept";
    /** Constant for turboism cubism model-extension intercept. */
    public static final String TURBOISM_CUBISM_MODEL_EXTENSION_INTERCEPT = "turboism.cubism.model-extension.intercept";
    /** Constant for turboism cubism blend-shape intercept. */
    public static final String TURBOISM_CUBISM_BLEND_SHAPE_INTERCEPT = "turboism.cubism.blend-shape.intercept";

    /**
     * Every permission id the runtime recognises, read from {@link Vocabulary}.
     *
     * <p>The resource rejects a duplicated entry at class initialization, so a repeated id
     * fails closed instead of drifting.
     */
    public static final Set<String> KNOWN_IDS = Vocabulary.idSet();

    private PermissionIds() {}

    /**
     * The canonical id vocabulary, read from the single resource every gate shares.
     *
     * <p>{@code permission-ids.txt} on the SDK classpath is the one enumeration of the ids the
     * framework recognises; the buildSrc plugin permission audit reads the same tracked file. The
     * file is the contract and the constants above are a typed view of it, so the SDK catalog and
     * the manifest-as-audit gate cannot drift apart.
     *
     * <p>Reading fails closed. A missing, empty or duplicated entry raises
     * {@link IllegalStateException} at first use instead of yielding a partial vocabulary that
     * would silently admit fewer ids than the framework ships.
     */
    static final class Vocabulary {

        /** Classpath location of the canonical vocabulary, relative to the SDK jar root. */
        static final String RESOURCE = "dev/turboism/sdk/permission/permission-ids.txt";

        private static final String COMMENT_PREFIX = "#";

        private static final List<String> IDS = load();

        private Vocabulary() {}

        /**
         * Returns every recognised permission id in declaration order.
         *
         * @return the immutable canonical id list
         */
        static List<String> ids() {
            return IDS;
        }

        /**
         * Returns every recognised permission id as a set.
         *
         * @return the immutable canonical id set
         */
        static Set<String> idSet() {
            return Set.copyOf(IDS);
        }

        /**
         * Reads the canonical vocabulary from the SDK classpath.
         *
         * @return the ids in file order
         * @throws IllegalStateException when the resource is absent, unreadable, empty or duplicated
         */
        private static List<String> load() {
            final ClassLoader loader = Vocabulary.class.getClassLoader();
            try (InputStream stream = loader != null
                    ? loader.getResourceAsStream(RESOURCE)
                    : ClassLoader.getSystemResourceAsStream(RESOURCE)) {
                if (stream == null) {
                    throw new IllegalStateException("Permission vocabulary resource is missing: " + RESOURCE);
                }
                return parse(stream);
            } catch (IOException failure) {
                throw new UncheckedIOException("Cannot read permission vocabulary " + RESOURCE, failure);
            }
        }

        /**
         * Parses one id per line, ignoring blank lines and {@code #} comments.
         *
         * @param stream the vocabulary bytes
         * @return the ids in file order
         * @throws IOException when the stream cannot be read
         * @throws IllegalStateException when the vocabulary is empty or repeats an id
         */
        static List<String> parse(final InputStream stream) throws IOException {
            final List<String> ids = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    final String id = line.trim();
                    if (id.isEmpty() || id.startsWith(COMMENT_PREFIX)) {
                        continue;
                    }
                    if (ids.contains(id)) {
                        throw new IllegalStateException("Permission vocabulary repeats id: " + id);
                    }
                    ids.add(id);
                }
            }
            if (ids.isEmpty()) {
                throw new IllegalStateException("Permission vocabulary declares no id: " + RESOURCE);
            }
            return List.copyOf(ids);
        }
    }
}
