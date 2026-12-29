package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTrackRef;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * MCP tool domain exposing animation document reads, implemented scene/keyframe/Bezier-handle writes,
 * playback control, and two-phase evaluated curve baking.
 *
 * <p>External motion file I/O (exporting {@code .motion3.json} and importing {@code .motion3.json}
 * or legacy {@code .mtn} motion files onto a Live2D model track) is exposed in
 * {@link dev.turboism.plugin.mcp.domain.session.McpDocumentFileDomain} via
 * {@value dev.turboism.plugin.mcp.domain.session.McpDocumentFileDomain#EXPORT_MOTION} and
 * {@value dev.turboism.plugin.mcp.domain.session.McpDocumentFileDomain#IMPORT_MOTION}.</p>
 */
public final class McpAnimationDomain {

    /** Constant or field for read. */
    public static final String READ = "turboism.animation.read";
    /** Constant or field for scene write. */
    public static final String SCENE_WRITE = "turboism.animation.scene.write";
    /** Constant or field for keyframe write. */
    public static final String KEYFRAME_WRITE = "turboism.animation.keyframe.write";
    /** Constant or field for keyframe batch write. */
    public static final String KEYFRAME_BATCH_WRITE = "turboism.animation.keyframe.batch_write";
    /** Constant or field for selection retime. */
    public static final String SELECTION_RETIME = "turboism.animation.selection.retime";
    /** Constant or field for keyframe paste. */
    public static final String KEYFRAME_PASTE = "turboism.animation.keyframe.paste";
    /** Constant or field for playback. */
    public static final String PLAYBACK = "turboism.animation.playback";
    /** Constant or field for bake. */
    public static final String BAKE = "turboism.animation.bake";
    /** Constant or field for form read. */
    public static final String FORM_READ = "turboism.animation.form.read";
    /** Constant or field for form write. */
    public static final String FORM_WRITE = "turboism.animation.form.write";
    /** Constant or field for effects read. */
    public static final String EFFECTS_READ = "turboism.animation.effects.read";
    /** Constant or field for effects write. */
    public static final String EFFECTS_WRITE = "turboism.animation.effects.write";
    /** Constant or field for bookmark read. */
    public static final String BOOKMARK_READ = "turboism.animation.bookmark.read";
    /** Constant or field for bookmark write. */
    public static final String BOOKMARK_WRITE = "turboism.animation.bookmark.write";
    /** Constant or field for template read. */
    public static final String TEMPLATE_READ = "turboism.animation.template.read";
    /** Constant or field for template apply. */
    public static final String TEMPLATE_APPLY = "turboism.animation.template.apply";
    /** Constant or field for resource read. */
    public static final String RESOURCE_READ = "turboism.animation.resource.read";
    /** Constant or field for resource write. */
    public static final String RESOURCE_WRITE = "turboism.animation.resource.write";

    static final int MAX_RESULTS_PER_SESSION = 128;
    static final Set<String> SOUND_EXTENSIONS = Set.of("wav", "mp3", "ogg", "m4a");
    static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "bmp", "psd", "tga");
    static final Set<String> MODEL_EXTENSIONS = Set.of("cmo3");
    static final Set<String> MOC3_EXTENSIONS = Set.of("moc3");

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpFileGrantDomain grants;
    private final Map<ResultKey, StoredResult> results = new HashMap<>();

    /**
     * Creates a new {@link McpAnimationDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     */
    public McpAnimationDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this(cubism, execution, null);
    }

    /**
     * Creates a new {@code McpAnimationDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param grants the grants
     */
    public McpAnimationDomain(
            final CubismFacade cubism, final McpExecutionBridge execution, final McpFileGrantDomain grants) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.grants = grants;
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> allReviewedVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> evalVersions = allReviewedVersions;
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpAnimationSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                allReviewedVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_timeline_read",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        allReviewedVersions,
                                        "Reads animation scenes, tracks, attributes, keyframes, and Bezier handles."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.sceneWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_scene_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Mutates animation scene lifecycle, scene properties, and track hierarchy/properties inside the scene's native Undo envelope."))),
                        execution,
                        this::sceneWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.keyframeWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_keyframe_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Mutates animation keyframes, curve types, Bezier handles, and attribute flags inside the scene's native Undo envelope."))),
                        execution,
                        this::keyframeWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.keyframeBatchWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_keyframe_batch_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Atomically applies up to 4096 multi-track keyframe, curve type, Bezier handle, easing preset, handle tidying, and frame-step operations in a single scene Undo transaction."))),
                        execution,
                        this::keyframeBatchWrite),
                McpAnimationRetimePasteSupport.selectionRetimeTool(this, execution, allReviewedVersions),
                McpAnimationRetimePasteSupport.keyframePasteTool(this, execution, allReviewedVersions),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.playbackDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-playback",
                                allReviewedVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_playback_control",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        allReviewedVersions,
                                        "Reads/seeks scene playhead frame and activates animation scenes."))),
                        execution,
                        this::playback),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.bakeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.bake",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_curve_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                evalVersions,
                                                "Two-phase evaluated curve baking: samples across frame range, restores playhead, writes in one Undo step."),
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_physics_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Non-dialog native physics-to-animation baking across all or filtered physics groups/outputs with two-loop settle pass, optimal Bezier curve fitting, ParamBreath exclusion, optional _COPY scene backup, and single native Undo step."))),
                        execution,
                        this::bake),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.formReadDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_form_read",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allReviewedVersions,
                                                "Reads Form Animation object tracks, keyframes, and control points on a Live2D model track."))),
                        execution,
                        this::formRead),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.formWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_form_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Creates, updates, or removes Form Animation keyframes inside a single native Undo envelope."))),
                        execution,
                        this::formWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.effectsReadDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                allReviewedVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_effects_read",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        allReviewedVersions,
                                        "Reads timeline EyeBlink and LipSync effects on a Live2D model track."))),
                        execution,
                        this::effectsRead),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.effectsWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_effects_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Updates timeline EyeBlink or LipSync effect on a Live2D model track inside a single native Undo step."))),
                        execution,
                        this::effectsWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.bookmarkReadDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-parameter-bookmark.read",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_bookmark_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allReviewedVersions,
                                                "Reads Animator parameter bookmark carrier tracks, titles, parameter lists, and label coordinates."))),
                        execution,
                        this::bookmarkRead),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.bookmarkWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-parameter-bookmark.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_bookmark_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Creates, edits, reorders, deletes, and cross-track copies Animator parameter bookmarks inside a single native Undo step."))),
                        execution,
                        this::bookmarkWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.templateReadDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                allReviewedVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_template_read",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        allReviewedVersions,
                                        "Captures an animation template from a track over a frame range."))),
                        execution,
                        this::templateRead),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.templateApplyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_template_apply",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Applies an animation template onto a target track inside a single native Undo step."))),
                        execution,
                        this::templateApply),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.resourceReadDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-resource.read",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_resource_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allReviewedVersions,
                                                "Reads the active animation document's resource tree, referencing tracks, and broken-link diagnostics."))),
                        execution,
                        this::resourceRead),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.resourceWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-resource.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_resource_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Renames or relinks linked animation resources and manages resource groups inside a single native Undo step."))),
                        execution,
                        this::resourceWrite)));
    }

    private Map<String, Object> resourceRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final boolean onlyBroken = Boolean.TRUE.equals(args.get("onlyBroken"));
            final AnimationResourceTree tree = document.resources();
            final List<Map<String, Object>> groups = tree.groups().stream()
                    .map(McpAnimationDomain::projectResourceGroup)
                    .toList();
            final List<AnimationResourceEntry> selectedEntries = onlyBroken ? tree.brokenEntries() : tree.entries();
            final List<Map<String, Object>> entries = selectedEntries.stream()
                    .map(McpAnimationDomain::projectResourceEntry)
                    .toList();
            final List<Map<String, Object>> brokenEntries = tree.brokenEntries().stream()
                    .map(McpAnimationDomain::projectResourceEntry)
                    .toList();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("animationName", document.animationName());
            out.put("rootGroupGuid", tree.rootGroupGuid().orElse(null));
            out.put("totalCount", tree.entries().size());
            out.put("brokenCount", tree.brokenEntries().size());
            out.put("groups", groups);
            out.put("entries", entries);
            out.put("brokenEntries", brokenEntries);
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> resourceWrite(final Map<String, Object> args) {
        return idempotentWrite(RESOURCE_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            String createdGuid = null;
            switch (action) {
                case "RENAME_RESOURCE" -> {
                    final String resourceGuid =
                            McpAnimationProjection.requireText(args.get("resourceGuid"), "resourceGuid");
                    final String newName = McpAnimationProjection.requireText(
                            args.get("newName") != null ? args.get("newName") : args.get("name"), "newName");
                    document.renameResource(resourceGuid, newName);
                }
                case "RELINK_RESOURCE" -> {
                    final String resourceGuid =
                            McpAnimationProjection.requireText(args.get("resourceGuid"), "resourceGuid");
                    final String grantId = McpAnimationProjection.requireText(args.get("grantId"), "grantId");
                    if (grants == null) {
                        throw new UnsupportedOperationException("File grant service is unavailable.");
                    }
                    final String session = McpRequestRegistry.currentSessionId();
                    if (session.isBlank()) {
                        throw new IllegalStateException("Session is required for file grant resolution.");
                    }
                    try (var lease = grants.consume(session, grantId, UserFileMode.READ)) {
                        document.relinkResource(resourceGuid, lease.handle());
                    }
                }
                case "CREATE_GROUP" -> {
                    final String parentGroupGuid = McpAnimationProjection.optionalText(args.get("parentGroupGuid"));
                    final String name = McpAnimationProjection.requireText(args.get("name"), "name");
                    final int index = args.get("index") == null
                            ? -1
                            : McpAnimationProjection.requireInt(args.get("index"), "index");
                    final AnimationResourceGroup created = document.createResourceGroup(parentGroupGuid, name, index);
                    createdGuid = created.guid();
                }
                case "RENAME_GROUP" -> {
                    final String groupGuid = McpAnimationProjection.requireText(args.get("groupGuid"), "groupGuid");
                    final String newName = McpAnimationProjection.requireText(
                            args.get("newName") != null ? args.get("newName") : args.get("name"), "newName");
                    document.renameResourceGroup(groupGuid, newName);
                }
                case "MOVE_ENTRY" -> {
                    final String entryGuid = McpAnimationProjection.requireText(args.get("entryGuid"), "entryGuid");
                    final String targetGroupGuid = McpAnimationProjection.optionalText(args.get("targetGroupGuid"));
                    final int index = args.get("index") == null
                            ? -1
                            : McpAnimationProjection.requireInt(args.get("index"), "index");
                    document.moveResourceEntry(entryGuid, targetGroupGuid, index);
                }
                case "REMOVE_GROUP" -> {
                    final String groupGuid = McpAnimationProjection.requireText(args.get("groupGuid"), "groupGuid");
                    document.removeResourceGroup(groupGuid);
                }
                default -> throw new IllegalArgumentException("Unsupported resource write action: " + action);
            }
            return writeResult(
                    McpAnimationProjection.requireText(args.get("operationId"), "operationId"), action, 1, createdGuid);
        });
    }

    static Map<String, Object> projectResourceGroup(final AnimationResourceGroup group) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("guid", group.guid());
        map.put("name", group.name());
        map.put("parentGroupGuid", group.parentGroupGuid().orElse(null));
        map.put("childEntryGuids", group.childEntryGuids());
        map.put("childGroupGuids", group.childGroupGuids());
        return map;
    }

    static Map<String, Object> projectResourceEntry(final AnimationResourceEntry entry) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("guid", entry.guid());
        map.put("name", entry.name());
        map.put("customName", entry.customName().orElse(null));
        map.put("parentGroupGuid", entry.parentGroupGuid().orElse(null));
        map.put("kind", entry.kind().name());
        map.put("sourcePath", entry.sourcePath().orElse(null));
        map.put("valid", entry.valid());
        map.put("available", entry.available());
        map.put("broken", entry.isBroken());
        map.put(
                "referencingTracks",
                entry.referencingTracks().stream()
                        .map(McpAnimationDomain::projectTrackRef)
                        .toList());
        return map;
    }

    static Map<String, Object> projectTrackRef(final AnimationResourceTrackRef ref) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("sceneGuid", ref.sceneGuid());
        map.put("sceneName", ref.sceneName());
        map.put("trackGuid", ref.trackGuid());
        map.put("trackName", ref.trackName());
        return map;
    }

    /**
     * Handles drop session.
     *
     * @param sessionId the session id
     */
    public synchronized void dropSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        results.keySet().removeIf(key -> key.session().equals(sessionId));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final String sceneGuid = McpAnimationProjection.optionalText(args.get("sceneGuid"));
            final boolean includeKeyframes = !Boolean.FALSE.equals(args.get("includeKeyframes"));
            final boolean includeFormAnimation = Boolean.TRUE.equals(args.get("includeFormAnimation"));
            final boolean includeCapabilities = Boolean.TRUE.equals(args.get("includeCapabilities"));
            final List<Map<String, Object>> scenes = new ArrayList<>();
            for (AnimationScene scene : document.scenes()) {
                if (sceneGuid != null && !sceneGuid.equals(scene.guid())) {
                    continue;
                }
                scenes.add(McpAnimationProjection.projectScene(
                        scene, includeKeyframes, includeFormAnimation, includeCapabilities));
            }
            if (sceneGuid != null && scenes.isEmpty()) {
                return error("NOT_FOUND");
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("animationName", document.animationName());
            out.put("sceneCount", document.sceneCount());
            out.put("currentSceneName", document.currentSceneName().orElse(null));
            out.put("sceneNames", document.sceneNames());
            out.put("scenes", scenes);
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> sceneWrite(final Map<String, Object> args) {
        return idempotentWrite(SCENE_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            String createdGuid = null;
            switch (action) {
                case "rename" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .rename(McpAnimationProjection.requireText(args.get("name"), "name"));
                case "activate" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .activate();
                case "setDefaultCurveType" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setDefaultCurveType(McpAnimationProjection.parseCurveType(args.get("curveType")));
                case "setDefaultPartCurveType" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setDefaultPartCurveType(McpAnimationProjection.parseCurveType(args.get("curveType")));
                case "setLockMarker" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setLockMarker(McpAnimationProjection.requireBool(args.get("lockMarker"), "lockMarker"));
                case "setFreezeMode" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setFreezeMode(McpAnimationProjection.requireBool(args.get("freezeMode"), "freezeMode"));
                case "setFreezePos" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setFreezePos(McpAnimationProjection.requireInt(args.get("freezePos"), "freezePos"));
                case "setFixAspect" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setFixAspect(McpAnimationProjection.requireBool(args.get("fixAspect"), "fixAspect"));
                case "setExportMotionFile" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setExportMotionFile(McpAnimationProjection.requireBool(
                                    args.get("exportMotionFile"), "exportMotionFile"));
                case "setLoopMotionEditAssist" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setLoopMotionEditAssist(McpAnimationProjection.requireBool(
                                    args.get("loopMotionEditAssist"), "loopMotionEditAssist"));
                case "create" -> {
                    final AnimationScene created =
                            document.createScene(McpAnimationProjection.requireText(args.get("name"), "name"));
                    if (args.get("startFrame") != null) {
                        created.setStartFrame(McpAnimationProjection.requireInt(args.get("startFrame"), "startFrame"));
                    }
                    if (args.get("durationFrames") != null) {
                        created.setDurationFrames(
                                McpAnimationProjection.requireInt(args.get("durationFrames"), "durationFrames"));
                    }
                    if (args.get("framesPerSecond") != null) {
                        created.setFramesPerSecond((float)
                                McpAnimationProjection.requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                    }
                    createdGuid = created.guid();
                }
                case "duplicate" -> {
                    final AnimationScene source = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final String name = McpAnimationProjection.requireText(args.get("name"), "name");
                    createdGuid = document.duplicateScene(source.guid(), name).guid();
                }
                case "reorder" ->
                    document.reorderScene(
                            McpAnimationProjection.requireText(args.get("sceneGuid"), "sceneGuid"),
                            McpAnimationProjection.requireInt(args.get("targetIndex"), "targetIndex"));
                case "delete" ->
                    document.deleteScene(McpAnimationProjection.requireText(args.get("sceneGuid"), "sceneGuid"));
                case "setTiming" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    boolean updated = false;
                    if (args.get("startFrame") != null) {
                        scene.setStartFrame(McpAnimationProjection.requireInt(args.get("startFrame"), "startFrame"));
                        updated = true;
                    }
                    if (args.get("durationFrames") != null) {
                        scene.setDurationFrames(
                                McpAnimationProjection.requireInt(args.get("durationFrames"), "durationFrames"));
                        updated = true;
                    }
                    if (args.get("framesPerSecond") != null) {
                        scene.setFramesPerSecond((float)
                                McpAnimationProjection.requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException(
                                "setTiming requires at least one of startFrame, durationFrames, or framesPerSecond");
                    }
                }
                case "setCanvas" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    boolean updated = false;
                    if (args.get("width") != null) {
                        scene.setWidth(McpAnimationProjection.requireInt(args.get("width"), "width"));
                        updated = true;
                    }
                    if (args.get("height") != null) {
                        scene.setHeight(McpAnimationProjection.requireInt(args.get("height"), "height"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setCanvas requires at least one of width or height");
                    }
                }
                case "setLoopMotion" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setLoopMotion(McpAnimationProjection.requireBool(args.get("loopMotion"), "loopMotion"));
                case "setWorkspaceRange" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setWorkspaceRange(
                                    McpAnimationProjection.requireInt(args.get("startFrame"), "startFrame"),
                                    McpAnimationProjection.requireInt(args.get("endFrame"), "endFrame"));
                case "setTag" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setTag(McpAnimationProjection.optionalText(args.get("tag")));
                case "setMarker" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .setMarker(
                                    McpAnimationProjection.requireInt(args.get("frame"), "frame"),
                                    McpAnimationProjection.requireText(args.get("label"), "label"));
                case "removeMarker" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .removeMarker(McpAnimationProjection.requireInt(args.get("frame"), "frame"));
                case "addGroupTrack" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    createdGuid = scene.addGroupTrack(McpAnimationProjection.requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addTrack" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrackKind kind = McpAnimationProjection.parseTrackKind(args.get("trackKind"));
                    final String trackName = McpAnimationProjection.requireText(args.get("name"), "name");
                    if (hasAssetBindingArgs(args)) {
                        createdGuid = withTrackAssetBinding(
                                kind,
                                args,
                                binding ->
                                        scene.addTrack(kind, trackName, binding).guid());
                    } else if (args.get("textStyle") != null) {
                        if (kind != AnimationTrackKind.TEXT) {
                            throw new IllegalArgumentException("textStyle is only supported for TEXT tracks");
                        }
                        createdGuid = scene.addTrack(
                                        kind,
                                        trackName,
                                        AnimationTrackAssetBinding.ofText(
                                                "", McpAnimationProjection.parseTextStyle(args.get("textStyle"))))
                                .guid();
                    } else {
                        createdGuid = scene.addTrack(kind, trackName).guid();
                    }
                }
                case "removeTrack" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .removeTrack(McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                case "reorderTrack" ->
                    McpAnimationProjection.resolveScene(
                                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")))
                            .reorderTrack(
                                    McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                                    McpAnimationProjection.requireInt(args.get("targetIndex"), "targetIndex"));
                case "setTrackProperties" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    boolean updated = false;
                    if (args.get("name") != null) {
                        track.setName(McpAnimationProjection.requireText(args.get("name"), "name"));
                        updated = true;
                    }
                    if (args.get("startFrame") != null) {
                        track.setStartFrame(McpAnimationProjection.requireInt(args.get("startFrame"), "startFrame"));
                        updated = true;
                    }
                    if (args.get("durationFrames") != null) {
                        track.setDurationFrames(
                                McpAnimationProjection.requireInt(args.get("durationFrames"), "durationFrames"));
                        updated = true;
                    }
                    if (args.get("visible") != null) {
                        track.setVisible(McpAnimationProjection.requireBool(args.get("visible"), "visible"));
                        updated = true;
                    }
                    if (args.get("editable") != null) {
                        track.setEditable(McpAnimationProjection.requireBool(args.get("editable"), "editable"));
                        updated = true;
                    }
                    if (args.get("muted") != null) {
                        track.setMuted(McpAnimationProjection.requireBool(args.get("muted"), "muted"));
                        updated = true;
                    }
                    if (args.get("repeat") != null) {
                        track.setRepeat(McpAnimationProjection.requireBool(args.get("repeat"), "repeat"));
                        updated = true;
                    }
                    if (args.get("guide") != null) {
                        track.setGuide(McpAnimationProjection.requireBool(args.get("guide"), "guide"));
                        updated = true;
                    }
                    if (args.get("soloSwitch") != null) {
                        track.setSoloSwitch(McpAnimationProjection.requireBool(args.get("soloSwitch"), "soloSwitch"));
                        updated = true;
                    }
                    if (args.get("internalOffset") != null) {
                        track.setInternalOffset(
                                McpAnimationProjection.requireInt(args.get("internalOffset"), "internalOffset"));
                        updated = true;
                    }
                    if (args.get("originPoint") != null) {
                        track.setOriginPoint(McpAnimationProjection.parseOriginPoint(args.get("originPoint")));
                        updated = true;
                    }
                    if (args.get("textStyle") != null) {
                        track.setTextStyle(McpAnimationProjection.parseTextStyle(args.get("textStyle")));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setTrackProperties requires at least one track property");
                    }
                }
                case "addChildGroup" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    createdGuid = track.addChildGroup(McpAnimationProjection.requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addChildTrack" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    final AnimationTrackKind childKind = McpAnimationProjection.parseTrackKind(args.get("trackKind"));
                    final String childName = McpAnimationProjection.requireText(args.get("name"), "name");
                    if (hasAssetBindingArgs(args)) {
                        createdGuid = withTrackAssetBinding(
                                childKind,
                                args,
                                binding -> track.addChildTrack(childKind, childName, binding)
                                        .guid());
                    } else if (args.get("textStyle") != null) {
                        if (childKind != AnimationTrackKind.TEXT) {
                            throw new IllegalArgumentException("textStyle is only supported for TEXT tracks");
                        }
                        createdGuid = track.addChildTrack(
                                        childKind,
                                        childName,
                                        AnimationTrackAssetBinding.ofText(
                                                "", McpAnimationProjection.parseTextStyle(args.get("textStyle"))))
                                .guid();
                    } else {
                        createdGuid = track.addChildTrack(childKind, childName).guid();
                    }
                }
                case "bindTrackAsset" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    withTrackAssetBinding(track.kind(), args, binding -> {
                        track.bindAsset(binding);
                        return null;
                    });
                }
                case "setTrackUserDataEvent" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    track.setUserDataEvent(
                            McpAnimationProjection.requireInt(args.get("frame"), "frame"),
                            McpAnimationProjection.requireString(args.get("value"), "value"));
                }
                case "removeTrackUserDataEvent" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeUserDataEvent(McpAnimationProjection.requireInt(args.get("frame"), "frame"));
                }
                case "moveChildTrack" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    track.moveChild(
                            McpAnimationProjection.requireText(args.get("childTrackGuid"), "childTrackGuid"),
                            McpAnimationProjection.requireInt(args.get("targetIndex"), "targetIndex"));
                }
                case "removeChildTrack" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeChild(McpAnimationProjection.requireText(args.get("childTrackGuid"), "childTrackGuid"));
                }
                case "setSceneTrackSettings" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    final Boolean workAreaReferenced = args.get("workAreaReferenced") == null
                            ? null
                            : McpAnimationProjection.requireBool(args.get("workAreaReferenced"), "workAreaReferenced");
                    final Boolean timeRemapped = args.get("timeRemapped") == null
                            ? null
                            : McpAnimationProjection.requireBool(args.get("timeRemapped"), "timeRemapped");
                    if (workAreaReferenced == null && timeRemapped == null) {
                        throw new IllegalArgumentException(
                                "setSceneTrackSettings requires workAreaReferenced or timeRemapped");
                    }
                    if (workAreaReferenced != null) {
                        track.setWorkAreaReferenced(workAreaReferenced);
                    }
                    if (timeRemapped != null) {
                        track.setTimeRemapped(timeRemapped);
                    }
                }
                case "setTextStyle" -> {
                    final AnimationScene scene = McpAnimationProjection.resolveScene(
                            document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = McpAnimationProjection.resolveTrack(
                            scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
                    track.setTextStyle(McpAnimationProjection.parseTextStyle(args.get("textStyle")));
                }
                default -> throw new IllegalArgumentException("Unsupported scene action: " + action);
            }
            return writeResult(
                    McpAnimationProjection.requireText(args.get("operationId"), "operationId"),
                    action,
                    null,
                    createdGuid);
        });
    }

    private Map<String, Object> keyframeBatchWrite(final Map<String, Object> args) {
        return idempotentWrite(KEYFRAME_BATCH_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final McpAnimationProjection.ParsedBatch parsedBatch =
                    McpAnimationProjection.parseBatchOperations(scene, args.get("operations"));
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operationId", McpAnimationProjection.requireText(args.get("operationId"), "operationId"));
            out.put("action", "batchWrite");
            if (parsedBatch.operations().isEmpty() && parsedBatch.hasCloseLoop()) {
                out.put("affectedCount", 0);
                out.put("appliedOperations", 0);
                out.put("affectedAttributes", 0);
                out.put("materializedKeyframes", 0);
                out.put("closedAttributes", parsedBatch.closedAttributes());
                out.put("skippedAttributes", parsedBatch.skippedAttributes());
                return McpWriteResults.envelope(out);
            }
            final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(parsedBatch.operations());
            out.put("affectedCount", result.appliedOperations());
            out.put("appliedOperations", result.appliedOperations());
            out.put("affectedAttributes", result.affectedAttributes());
            out.put("materializedKeyframes", result.materializedKeyframes());
            if (parsedBatch.hasCloseLoop()) {
                out.put("closedAttributes", parsedBatch.closedAttributes());
                out.put("skippedAttributes", parsedBatch.skippedAttributes());
            }
            return McpWriteResults.envelope(out);
        });
    }

    private Map<String, Object> keyframeWrite(final Map<String, Object> args) {
        return idempotentWrite(KEYFRAME_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final String trackGuid = McpAnimationProjection.optionalText(args.get("trackGuid"));
            final AnimationAttribute attribute = McpAnimationProjection.resolveAttribute(
                    scene, trackGuid, McpAnimationProjection.requireText(args.get("attributeGuid"), "attributeGuid"));
            Integer affected = null;
            switch (action) {
                case "setScalar" -> {
                    final int frame = McpAnimationProjection.requireInt(args.get("frame"), "frame");
                    final double value = McpAnimationProjection.requireDouble(args.get("value"), "value");
                    if (args.get("curveType") != null) {
                        attribute.setKeyframe(
                                frame, value, McpAnimationProjection.parseCurveType(args.get("curveType")));
                    } else {
                        attribute.setKeyframe(frame, value);
                    }
                    affected = 1;
                }
                case "setPoint" -> {
                    attribute.setKeyframe(
                            McpAnimationProjection.requireInt(args.get("frame"), "frame"),
                            (float) McpAnimationProjection.requireDouble(args.get("x"), "x"),
                            (float) McpAnimationProjection.requireDouble(args.get("y"), "y"));
                    affected = 1;
                }
                case "remove" -> {
                    attribute.removeKeyframe(McpAnimationProjection.requireInt(args.get("frame"), "frame"));
                    affected = 1;
                }
                case "offset" ->
                    affected = attribute.offsetKeyframes(
                            McpAnimationProjection.requireInt(args.get("frameDelta"), "frameDelta"));
                case "scaleTimes" ->
                    affected = attribute.scaleKeyframeTimes(
                            McpAnimationProjection.requireDouble(args.get("factor"), "factor"),
                            McpAnimationProjection.requireInt(args.get("originFrame"), "originFrame"));
                case "quantize" ->
                    affected = attribute.quantizeKeyframes(
                            McpAnimationProjection.requireInt(args.get("stepFrames"), "stepFrames"));
                case "copyFrom" -> {
                    final AnimationAttribute source = McpAnimationProjection.resolveAttribute(
                            scene,
                            null,
                            McpAnimationProjection.requireText(args.get("sourceAttributeGuid"), "sourceAttributeGuid"));
                    affected = attribute.copyKeyframesFrom(source, Boolean.TRUE.equals(args.get("replace")));
                }
                case "applyCurveType" -> {
                    final AnimationCurveType curveType = McpAnimationProjection.parseCurveType(args.get("curveType"));
                    if (args.get("fromFrame") != null || args.get("toFrame") != null) {
                        affected = attribute.applyCurveType(
                                curveType,
                                McpAnimationProjection.requireInt(args.get("fromFrame"), "fromFrame"),
                                McpAnimationProjection.requireInt(args.get("toFrame"), "toFrame"));
                    } else {
                        affected = attribute.applyCurveType(curveType);
                    }
                }
                case "setBezierHandles" -> {
                    final int frame = McpAnimationProjection.requireInt(args.get("frame"), "frame");
                    final AnimationBezierHandle inHandle = McpAnimationProjection.optionalHandle(args.get("inHandle"));
                    final AnimationBezierHandle outHandle =
                            McpAnimationProjection.optionalHandle(args.get("outHandle"));
                    attribute.setBezierHandles(frame, inHandle, outHandle);
                    affected = 1;
                }
                case "setInHandle" -> {
                    attribute.setInHandle(
                            McpAnimationProjection.requireInt(args.get("frame"), "frame"),
                            McpAnimationProjection.requireHandle(args.get("inHandle"), "inHandle"));
                    affected = 1;
                }
                case "setOutHandle" -> {
                    attribute.setOutHandle(
                            McpAnimationProjection.requireInt(args.get("frame"), "frame"),
                            McpAnimationProjection.requireHandle(args.get("outHandle"), "outHandle"));
                    affected = 1;
                }
                case "setForceFixSmoothHandle" -> {
                    attribute.setForceFixSmoothHandle(
                            McpAnimationProjection.requireInt(args.get("frame"), "frame"),
                            McpAnimationProjection.requireBool(
                                    args.get("forceFixSmoothHandle"), "forceFixSmoothHandle"));
                    affected = 1;
                }
                case "record" -> {
                    final AnimationCurveType curveType = args.get("curveType") != null
                            ? McpAnimationProjection.parseCurveType(args.get("curveType"))
                            : scene.defaultCurveType();
                    attribute.recordKeyframe(McpAnimationProjection.requireInt(args.get("frame"), "frame"), curveType);
                    affected = 1;
                }
                case "setAttributeProperties" -> {
                    boolean updated = false;
                    if (args.get("active") != null) {
                        attribute.setActive(McpAnimationProjection.requireBool(args.get("active"), "active"));
                        updated = true;
                    }
                    if (args.get("editable") != null) {
                        attribute.setEditable(McpAnimationProjection.requireBool(args.get("editable"), "editable"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException(
                                "setAttributeProperties requires at least one of active or editable");
                    }
                    affected = 1;
                }
                case "setFade" -> {
                    final boolean hasIn = args.containsKey("fadeInMillis");
                    final boolean hasOut = args.containsKey("fadeOutMillis");
                    if (!hasIn && !hasOut) {
                        throw new IllegalArgumentException(
                                "setFade requires at least one of fadeInMillis or fadeOutMillis");
                    }
                    final OptionalInt inMillis = hasIn
                            ? McpAnimationProjection.optionalNullableInt(args.get("fadeInMillis"), "fadeInMillis")
                            : OptionalInt.empty();
                    final OptionalInt outMillis = hasOut
                            ? McpAnimationProjection.optionalNullableInt(args.get("fadeOutMillis"), "fadeOutMillis")
                            : OptionalInt.empty();
                    if (hasIn && hasOut) {
                        attribute.setFadeMillis(inMillis, outMillis);
                    } else if (hasIn) {
                        attribute.setFadeInMillis(inMillis);
                    } else {
                        attribute.setFadeOutMillis(outMillis);
                    }
                    affected = 1;
                }
                default -> throw new IllegalArgumentException("Unsupported keyframe action: " + action);
            }
            return writeResult(
                    McpAnimationProjection.requireText(args.get("operationId"), "operationId"), action, affected, null);
        });
    }

    private Map<String, Object> playback(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            switch (action) {
                case "getPlayhead" -> {}
                case "seek" -> scene.seekTo(McpAnimationProjection.requireInt(args.get("frame"), "frame"));
                case "activateScene" -> scene.activate();
                default -> throw new IllegalArgumentException("Unsupported playback action: " + action);
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("action", action);
            out.put("sceneGuid", scene.guid());
            out.put("sceneName", scene.name());
            out.put("playheadFrame", scene.playheadFrame());
            out.put("current", scene.current());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> bake(final Map<String, Object> args) {
        return idempotentWrite(BAKE, args, () -> {
            final String mode = McpAnimationProjection.optionalText(args.get("mode"));
            if (mode == null || "evaluated".equals(mode)) {
                return execution.ui(() -> bakeEvaluated(args));
            }
            if ("physics".equals(mode)) {
                return bakePhysics(args);
            }
            throw new IllegalArgumentException("Unsupported bake mode: " + mode);
        });
    }

    private Map<String, Object> bakeEvaluated(final Map<String, Object> args) {
        final AnimationDocument document = requireAnimationDocument();
        final AnimationScene scene = McpAnimationProjection.resolveScene(
                document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
        final AnimationAttribute attribute = McpAnimationProjection.resolveAttribute(
                scene,
                McpAnimationProjection.optionalText(args.get("trackGuid")),
                McpAnimationProjection.requireText(args.get("attributeGuid"), "attributeGuid"));
        final int fromFrame = McpAnimationProjection.requireInt(args.get("fromFrame"), "fromFrame");
        final int toFrame = McpAnimationProjection.requireInt(args.get("toFrame"), "toFrame");
        final int stepFrames = McpAnimationProjection.requireInt(args.get("stepFrames"), "stepFrames");
        final AnimationCurveType curveType = args.get("curveType") != null
                ? McpAnimationProjection.parseCurveType(args.get("curveType"))
                : scene.defaultCurveType();
        final int baked = attribute.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType);
        return writeResult(
                McpAnimationProjection.requireText(args.get("operationId"), "operationId"), "bake", baked, null);
    }

    private Map<String, Object> formRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final AnimationTrack track = McpAnimationProjection.resolveTrack(
                    scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
            final AnimationFormAnimation formAnim = track.formAnimation()
                    .orElseThrow(() ->
                            new IllegalArgumentException("Track does not support Form Animation: " + track.guid()));
            final AnimationFormScope scopeFilter =
                    args.get("scope") != null ? McpAnimationProjection.parseFormScope(args.get("scope")) : null;
            final String objectGuidFilter = McpAnimationProjection.optionalText(args.get("objectGuid"));
            final Integer sampleFrame = args.get("sampleFrame") != null
                    ? McpAnimationProjection.requireInt(args.get("sampleFrame"), "sampleFrame")
                    : null;
            final boolean includeLegacyPoints = McpDomainSupport.optionalBoolean(args, "includeLegacyPoints", false);
            final List<AnimationFormObjectSnapshot> snapshots = formAnim.readObjectSnapshots(
                    Optional.ofNullable(scopeFilter),
                    Optional.ofNullable(objectGuidFilter),
                    Optional.ofNullable(sampleFrame));
            final List<Map<String, Object>> projectedTracks = new ArrayList<>(snapshots.size());
            for (AnimationFormObjectSnapshot snapshot : snapshots) {
                projectedTracks.add(McpAnimationProjection.projectFormObjectTrack(
                        snapshot, sampleFrame != null, includeLegacyPoints));
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", track.guid());
            out.put(
                    "formEditEffect",
                    track.formEditEffect()
                            .map(McpAnimationProjection::projectFormEdit)
                            .orElse(null));
            out.put("tracks", projectedTracks);
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> formWrite(final Map<String, Object> args) {
        return idempotentWrite(FORM_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final AnimationTrack track = McpAnimationProjection.resolveTrack(
                    scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
            if ("setFormEditEffect".equals(action)) {
                final AnimationFormEditEffect effect = new AnimationFormEditEffect(
                        McpAnimationProjection.requireBool(args.get("applyEditResult"), "applyEditResult"),
                        McpAnimationProjection.requireBool(args.get("localFormAnimation"), "localFormAnimation"),
                        McpAnimationProjection.requireBool(args.get("flattenView"), "flattenView"));
                track.setFormEditEffect(effect);
                return writeResult(
                        McpAnimationProjection.requireText(args.get("operationId"), "operationId"), action, 1, null);
            }
            final AnimationFormAnimation formAnim = track.formAnimation()
                    .orElseThrow(() ->
                            new IllegalArgumentException("Track does not support Form Animation: " + track.guid()));
            final String objectGuid = McpAnimationProjection.requireText(args.get("objectGuid"), "objectGuid");
            final AnimationFormScope scope = McpAnimationProjection.parseFormScope(args.get("scope"));
            final int frame = McpAnimationProjection.requireInt(args.get("frame"), "frame");
            switch (action) {
                case "createFormKeyframe" -> {
                    final boolean copyPreviousForm = !Boolean.FALSE.equals(args.get("copyPreviousForm"));
                    formAnim.createKeyframe(objectGuid, scope, frame, copyPreviousForm);
                }
                case "updateFormKeyframe" -> {
                    if (McpAnimationProjection.hasExtendedFormPatchArgs(args)) {
                        formAnim.updateKeyframe(objectGuid, scope, frame, McpAnimationProjection.parseFormPatch(args));
                    } else {
                        final List<AnimationFormPoint> points =
                                McpAnimationProjection.parseFormPoints(args.get("points"));
                        formAnim.updateKeyframePoints(objectGuid, scope, frame, points);
                    }
                }
                case "removeFormKeyframe" -> formAnim.removeKeyframe(objectGuid, scope, frame);
                case "resetFormKeyframe" -> formAnim.resetKeyframe(objectGuid, scope, frame);
                default -> throw new IllegalArgumentException("Unsupported form action: " + action);
            }
            return writeResult(
                    McpAnimationProjection.requireText(args.get("operationId"), "operationId"), action, 1, null);
        });
    }

    static boolean hasAssetBindingArgs(final Map<String, Object> args) {
        return args.get("assetGrantId") != null
                || args.get("textContent") != null
                || args.get("linkedSceneGuid") != null;
    }

    private <T> T withTrackAssetBinding(
            final AnimationTrackKind kind,
            final Map<String, Object> args,
            final java.util.function.Function<AnimationTrackAssetBinding, T> consumer) {
        final String assetGrantId = McpAnimationProjection.optionalText(args.get("assetGrantId"));
        final Object rawTextContent = args.get("textContent");
        final String linkedSceneGuid = McpAnimationProjection.optionalText(args.get("linkedSceneGuid"));
        int provided =
                (assetGrantId != null ? 1 : 0) + (rawTextContent != null ? 1 : 0) + (linkedSceneGuid != null ? 1 : 0);
        if (provided != 1) {
            throw new IllegalArgumentException("Specify exactly one of assetGrantId, textContent, or linkedSceneGuid");
        }
        if (assetGrantId != null) {
            if (grants == null) {
                throw new UnsupportedOperationException("File grant service is unavailable.");
            }
            final String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) {
                throw new IllegalStateException("Session is required for file grant resolution.");
            }
            final Set<String> allowedExtensions = McpAnimationProjection.allowedExtensionsForTrackKind(kind);
            try (var lease = grants.consume(session, assetGrantId, UserFileMode.READ, allowedExtensions, false)) {
                return consumer.apply(AnimationTrackAssetBinding.ofFile(lease.handle()));
            }
        }
        if (rawTextContent != null) {
            final String text = McpAnimationProjection.requireString(rawTextContent, "textContent");
            final Object rawTextStyle = args.get("textStyle");
            if (rawTextStyle != null) {
                return consumer.apply(
                        AnimationTrackAssetBinding.ofText(text, McpAnimationProjection.parseTextStyle(rawTextStyle)));
            }
            return consumer.apply(AnimationTrackAssetBinding.ofText(text));
        }
        if (args.get("textStyle") != null) {
            throw new IllegalArgumentException("textStyle cannot be combined with assetGrantId or linkedSceneGuid");
        }
        return consumer.apply(AnimationTrackAssetBinding.ofScene(
                linkedSceneGuid, McpDomainSupport.optionalBoolean(args, "resetEffects", true)));
    }

    private Map<String, Object> bakePhysics(final Map<String, Object> args) {
        final String operationId = McpAnimationProjection.requireText(args.get("operationId"), "operationId");
        final String requestedAnimName = McpAnimationProjection.optionalText(args.get("animationName"));
        final String requestedSceneGuid = McpAnimationProjection.optionalText(args.get("sceneGuid"));
        final String requestedTrackGuid = McpAnimationProjection.optionalText(args.get("trackGuid"));
        final Optional<Integer> startFrame = args.get("fromFrame") != null
                ? Optional.of(McpAnimationProjection.requireInt(args.get("fromFrame"), "fromFrame"))
                : Optional.empty();
        final Optional<Integer> endFrame = args.get("toFrame") != null
                ? Optional.of(McpAnimationProjection.requireInt(args.get("toFrame"), "toFrame"))
                : Optional.empty();
        final Set<String> groupIds =
                new LinkedHashSet<>(parseStringList(args.get("physicsGroupIds"), "physicsGroupIds"));
        final Set<ParameterId> outputParamIds = new LinkedHashSet<>();
        for (final String paramId : parseStringList(args.get("outputParameterIds"), "outputParameterIds")) {
            outputParamIds.add(new ParameterId(paramId));
        }
        final Optional<Double> physicsFps = args.get("physicsFps") != null
                ? Optional.of(McpAnimationProjection.requireDouble(args.get("physicsFps"), "physicsFps"))
                : Optional.empty();
        final boolean includeBreath = Boolean.FALSE.equals(args.get("excludeBreathParameter"));
        final PhysicsSettings.CurveMode curveMode = args.get("curveMode") != null
                ? parsePhysicsCurveMode(args.get("curveMode"))
                : PhysicsSettings.CurveMode.OPTIMAL_CURVE;
        final boolean duplicateBackup = Boolean.TRUE.equals(args.get("duplicateSceneBackup"));

        final ResolvedPhysicsBakeTarget resolved = execution.ui(() -> {
            final CubismModel activeModel = cubism.model().active();
            if (activeModel == null) {
                throw new NoActiveDocumentException();
            }
            final List<AnimationDocument> documents = activeModel.animationDocuments();
            if (documents.isEmpty()) {
                throw new NoAnimationDocumentException();
            }
            final AnimationDocument document = requestedAnimName == null
                    ? documents.get(0)
                    : documents.stream()
                            .filter(doc -> requestedAnimName.equals(doc.animationName()))
                            .findFirst()
                            .orElseThrow(() ->
                                    new NoSuchElementException("Unknown animation document: " + requestedAnimName));
            final AnimationScene scene = McpAnimationProjection.resolveScene(document, requestedSceneGuid);
            final AnimationTrack track = requestedTrackGuid != null
                    ? McpAnimationProjection.resolveTrack(scene, requestedTrackGuid)
                    : findFirstModelTrack(scene.tracks())
                            .orElseThrow(() -> new NoSuchElementException(
                                    "No LIVE2D_MODEL track found in scene: " + scene.guid()));
            return new ResolvedPhysicsBakeTarget(
                    activeModel, document.animationName(), scene.guid(), scene.name(), track.guid());
        });

        final PhysicsSettings.PhysicsBakeRequest request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget(
                        resolved.animationName(), resolved.sceneGuid(), resolved.trackGuid()),
                startFrame,
                endFrame,
                groupIds,
                outputParamIds,
                physicsFps,
                includeBreath,
                curveMode,
                duplicateBackup);
        final PhysicsSettings.PhysicsBakeResult result =
                execution.stage(() -> resolved.activeModel().bakePhysicsAsync(request));

        final Map<String, Integer> keyframesByParam = new LinkedHashMap<>();
        result.keyframeCountsByParameter().forEach((paramId, count) -> keyframesByParam.put(paramId.value(), count));
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", operationId);
        out.put("action", "bakePhysics");
        out.put("affectedCount", result.totalKeyframesWritten());
        out.put("createdGuid", result.backupSceneGuid().orElse(null));
        out.put("mode", "physics");
        out.put("animationName", result.animationName());
        out.put("sceneGuid", result.sceneGuid());
        out.put("trackGuid", result.trackGuid());
        out.put("startFrame", result.fromFrame());
        out.put("endFrame", result.toFrame());
        out.put("physicsFps", result.framesPerSecond());
        out.put("curveMode", result.curveMode().name());
        out.put("backupSceneGuid", result.backupSceneGuid().orElse(null));
        out.put("backupSceneName", result.backupSceneGuid().isPresent() ? resolved.sceneName() + "_COPY" : null);
        out.put(
                "bakedParameterIds",
                result.keyframeCountsByParameter().keySet().stream()
                        .map(ParameterId::value)
                        .toList());
        out.put("keyframesByParameter", keyframesByParam);
        return McpWriteResults.envelope(out);
    }

    static Optional<AnimationTrack> findFirstModelTrack(final List<AnimationTrack> tracks) {
        for (final AnimationTrack track : tracks) {
            if (track.kind() == AnimationTrackKind.LIVE2D_MODEL) {
                return Optional.of(track);
            }
            final Optional<AnimationTrack> nested = findFirstModelTrack(track.children());
            if (nested.isPresent()) {
                return nested;
            }
        }
        return Optional.empty();
    }

    static List<String> parseStringList(final Object raw, final String field) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array of strings");
        }
        final List<String> values = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException(field + " elements must be non-blank strings");
            }
            values.add(text);
        }
        return List.copyOf(values);
    }

    static PhysicsSettings.CurveMode parsePhysicsCurveMode(final Object raw) {
        final String text = McpAnimationProjection.requireText(raw, "curveMode");
        try {
            return PhysicsSettings.CurveMode.valueOf(text);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unsupported physics curveMode: " + text, failure);
        }
    }

    Map<String, Object> idempotentWrite(
            final String tool,
            final Map<String, Object> args,
            final java.util.function.Supplier<Map<String, Object>> action) {
        final String session = McpRequestRegistry.currentSessionId();
        final String operationId;
        try {
            operationId = McpAnimationProjection.requireText(args.get("operationId"), "operationId");
        } catch (IllegalArgumentException failure) {
            return error("INVALID_ARGUMENT");
        }
        final String fingerprint = McpWriteResults.digest(Map.of("tool", tool, "args", args));
        final ResultKey key = new ResultKey(session, tool + ":" + operationId);
        synchronized (this) {
            final StoredResult existing = results.get(key);
            if (existing != null) {
                return existing.fingerprint().equals(fingerprint) ? existing.output() : error("OPERATION_ID_CONFLICT");
            }
            if (!session.isBlank()
                    && McpWriteResults.sessionEntryCount(results, ResultKey::session, session)
                            >= MAX_RESULTS_PER_SESSION) {
                return error("RESULT_STORE_FULL");
            }
        }
        try {
            final Map<String, Object> output = action.get();
            if (!session.isBlank()) {
                synchronized (this) {
                    results.put(key, new StoredResult(fingerprint, output));
                }
            }
            return output;
        } catch (java.util.concurrent.CancellationException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    AnimationDocument requireAnimationDocument() {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) throw new NoActiveDocumentException();
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) throw new NoAnimationDocumentException();
        return documents.get(0);
    }

    private Map<String, Object> effectsRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final AnimationTrack track = McpAnimationProjection.resolveTrack(
                    scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", track.guid());
            out.put(
                    "eyeBlinkEffect",
                    track.eyeBlinkEffect()
                            .map(McpAnimationProjection::projectEyeBlink)
                            .orElse(null));
            out.put(
                    "lipSyncEffect",
                    track.lipSyncEffect()
                            .map(McpAnimationProjection::projectLipSync)
                            .orElse(null));
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> effectsWrite(final Map<String, Object> args) {
        return idempotentWrite(EFFECTS_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final AnimationTrack track = McpAnimationProjection.resolveTrack(
                    scene, McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"));
            final boolean active = McpAnimationProjection.requireBool(args.get("active"), "active");
            final String name = McpAnimationProjection.requireString(args.get("name"), "name");
            final List<ParameterId> targetParameterIds =
                    McpAnimationProjection.parseParameterIds(args.get("targetParameterIds"));
            final boolean invert = McpAnimationProjection.requireBool(args.get("invert"), "invert");
            final boolean relative = McpAnimationProjection.requireBool(args.get("relative"), "relative");
            switch (action) {
                case "setEyeBlink" ->
                    track.setEyeBlinkEffect(
                            new AnimationEyeBlinkEffect(active, name, targetParameterIds, invert, relative));
                case "setLipSync" -> {
                    final String syncGuid = McpAnimationProjection.optionalText(args.get("syncTrackGuid"));
                    track.setLipSyncEffect(new AnimationLipSyncEffect(
                            active, name, targetParameterIds, Optional.ofNullable(syncGuid), invert, relative));
                }
                default -> throw new IllegalArgumentException("Unsupported effects action: " + action);
            }
            return writeResult(
                    McpAnimationProjection.requireText(args.get("operationId"), "operationId"), action, 1, null);
        });
    }

    private Map<String, Object> templateRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final String trackGuid = McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid");
            final int startFrame = McpAnimationProjection.requireInt(args.get("startFrame"), "startFrame");
            final int endFrame = McpAnimationProjection.requireInt(args.get("endFrame"), "endFrame");
            final AnimationTemplate template = scene.captureTemplate(trackGuid, startFrame, endFrame);
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", trackGuid);
            out.put("startFrame", template.startFrame());
            out.put("endFrame", template.endFrame());
            out.put(
                    "rows",
                    template.rows().stream()
                            .map(McpAnimationProjection::projectTemplateRow)
                            .toList());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> templateApply(final Map<String, Object> args) {
        return idempotentWrite(TEMPLATE_APPLY, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final String targetTrackGuid =
                    McpAnimationProjection.requireText(args.get("targetTrackGuid"), "targetTrackGuid");
            final int targetStartFrame =
                    McpAnimationProjection.requireInt(args.get("targetStartFrame"), "targetStartFrame");
            final boolean replaceExisting = Boolean.TRUE.equals(args.get("replaceExisting"));
            final AnimationTemplate template = McpAnimationProjection.parseTemplate(args.get("template"));
            final AnimationTemplateApplyResult result =
                    scene.applyTemplate(template, targetTrackGuid, targetStartFrame, replaceExisting);
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operationId", McpAnimationProjection.requireText(args.get("operationId"), "operationId"));
            out.put("action", "applyTemplate");
            out.put("affectedCount", result.writtenKeyframes());
            out.put("createdGuid", null);
            out.put("matchedAttributes", result.matchedAttributes());
            out.put("writtenKeyframes", result.writtenKeyframes());
            out.put("unmatchedAttributeIds", result.unmatchedAttributeIds());
            return McpWriteResults.envelope(out);
        });
    }

    private Map<String, Object> bookmarkRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot snapshot =
                    cubism.animationParameterBookmarks().scene(scene.name());
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneName", scene.name());
            out.put("sceneGuid", scene.guid());
            out.put("carrierTrackGuids", snapshot.carrierTrackGuids());
            out.put(
                    "tracks",
                    snapshot.tracks().stream()
                            .map(McpAnimationProjection::projectBookmarkTrack)
                            .toList());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> bookmarkWrite(final Map<String, Object> args) {
        return idempotentWrite(BOOKMARK_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationProjection.resolveScene(
                    document, McpAnimationProjection.optionalText(args.get("sceneGuid")));
            final String action = McpAnimationProjection.requireText(args.get("action"), "action");
            final String operationId = McpAnimationProjection.requireText(args.get("operationId"), "operationId");
            final AnimationParameterBookmarkService bookmarks = cubism.animationParameterBookmarks();
            final String sceneName = scene.name();
            switch (action) {
                case "createLabel" ->
                    bookmarks.createLabel(new AnimationParameterBookmarkService.ParameterBookmarkCreateRequest(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireString(args.get("title"), "title"),
                            McpAnimationProjection.parseParameterIds(args.get("paramIds")),
                            McpAnimationProjection.parseBookmarkPosition(args)));
                case "renameLabel" ->
                    bookmarks.renameLabel(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireInt(args.get("labelIndex"), "labelIndex"),
                            McpAnimationProjection.requireString(args.get("title"), "title"));
                case "updateParameters" ->
                    bookmarks.updateLabelParameters(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireInt(args.get("labelIndex"), "labelIndex"),
                            McpAnimationProjection.parseParameterIds(args.get("paramIds")));
                case "updatePosition" ->
                    bookmarks.updateLabelPosition(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireInt(args.get("labelIndex"), "labelIndex"),
                            McpAnimationProjection.parseBookmarkPosition(args));
                case "deleteLabel" ->
                    bookmarks.deleteLabel(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireInt(args.get("labelIndex"), "labelIndex"));
                case "moveLabel" ->
                    bookmarks.moveLabel(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireInt(args.get("labelIndex"), "labelIndex"),
                            McpAnimationProjection.requireInt(args.get("toIndex"), "toIndex"));
                case "moveCarrierTrack" ->
                    bookmarks.moveCarrierTrack(
                            sceneName,
                            McpAnimationProjection.requireText(args.get("trackGuid"), "trackGuid"),
                            McpAnimationProjection.requireInt(args.get("toIndex"), "toIndex"));
                case "copyLabels" -> {
                    final AnimationParameterBookmarkService.ParameterBookmarkCopyResult copied =
                            bookmarks.copyLabels(new AnimationParameterBookmarkService.ParameterBookmarkCopyRequest(
                                    sceneName,
                                    McpAnimationProjection.requireText(args.get("sourceTrackGuid"), "sourceTrackGuid"),
                                    McpAnimationProjection.requireTextList(
                                            args.get("targetTrackGuids"), "targetTrackGuids"),
                                    McpAnimationProjection.parseIntegerList(args.get("labelIndices")),
                                    McpAnimationProjection.parseConflictPolicy(args.get("conflictPolicy"))));
                    final Map<String, Object> copyOut = new LinkedHashMap<>();
                    copyOut.put("ok", true);
                    copyOut.put("operationId", operationId);
                    copyOut.put("action", action);
                    copyOut.put("affectedCount", copied.copiedCount());
                    copyOut.put("skippedCount", copied.skippedCount());
                    copyOut.put(
                            "targets",
                            copied.targets().stream()
                                    .map(McpAnimationProjection::projectBookmarkCopyTarget)
                                    .toList());
                    return McpWriteResults.envelope(copyOut);
                }
                default -> throw new IllegalArgumentException("Unsupported bookmark action: " + action);
            }
            return writeResult(operationId, action, 1, null);
        });
    }

    static Map<String, Object> writeResult(
            final String operationId, final String action, final Integer affectedCount, final String createdGuid) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", operationId);
        out.put("action", action);
        if (affectedCount != null) out.put("affectedCount", affectedCount);
        if (createdGuid != null) {
            out.put("createdGuid", createdGuid);
        }
        return McpWriteResults.envelope(out);
    }

    static Map<String, Object> error(final String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    static String errorCode(final RuntimeException failure) {
        if (failure instanceof NoActiveDocumentException) return "NO_ACTIVE_DOCUMENT";
        if (failure instanceof NoAnimationDocumentException) return "NO_ANIMATION_DOCUMENT";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException || failure instanceof CubismPermissionException)
            return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException || failure instanceof CubismEditorApiUnavailableException)
            return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "WRITE_FAILED";
    }

    record ResultKey(String session, String id) {}

    record StoredResult(String fingerprint, Map<String, Object> output) {}

    record ResolvedPhysicsBakeTarget(
            CubismModel activeModel, String animationName, String sceneGuid, String sceneName, String trackGuid) {}

    static final class NoActiveDocumentException extends RuntimeException {}

    static final class NoAnimationDocumentException extends RuntimeException {}
}
