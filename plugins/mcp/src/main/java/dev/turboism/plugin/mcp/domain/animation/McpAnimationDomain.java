package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.*;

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
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTrackRef;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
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
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * MCP tool domain exposing animation document reads, implemented scene/keyframe/Bezier-handle writes,
 * playback control, and two-phase evaluated curve baking.
 *
 * <p>External motion file I/O (exporting {@code .motion3.json} and importing {@code .motion3.json}
 * or legacy {@code .mtn} motion files onto a Live2D model track) is exposed in
 * {@link dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileDomain} via
 * {@value dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileDomain#EXPORT_MOTION} and
 * {@value dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileDomain#IMPORT_MOTION}.</p>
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
    /** Constant or field for cyclic loop phase offset. */
    public static final String LOOP_PHASE_OFFSET = "turboism.animation.loop.phase_offset";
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
    private final McpAnimationWriteHandler writeHandler = new McpAnimationWriteHandler(this);
    private final McpAnimationAuxHandler auxHandler = new McpAnimationAuxHandler(this);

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
                        writeHandler::sceneWrite),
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
                        writeHandler::keyframeWrite),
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
                        writeHandler::keyframeBatchWrite),
                McpAnimationRetimePasteSupport.selectionRetimeTool(this, execution, allReviewedVersions),
                McpAnimationRetimePasteSupport.keyframePasteTool(this, execution, allReviewedVersions),
                McpAnimationLoopPhaseOffsetSupport.loopPhaseOffsetTool(this, execution, allReviewedVersions),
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
                                                "Non-dialog native physics-to-animation baking across all or filtered physics groups/outputs with two-loop settle pass, optimal Bezier curve fitting, ParamBreath exclusion, optional _COPY scene backup, and single native Undo step."),
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_lip_sync_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Bakes CMvEffect_LipSync onto target Live2D parameter curves in one native Undo step with optional source-effect clearing."),
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_eye_blink_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Bakes CMvEffect_EyeBlink onto target Live2D parameter curves in one native Undo step with optional source-effect clearing."))),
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
                        auxHandler::effectsRead),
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
                        auxHandler::effectsWrite),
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
                        auxHandler::bookmarkRead),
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
                        auxHandler::bookmarkWrite),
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
                        auxHandler::templateRead),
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
                        auxHandler::templateApply),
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
            final String action = requireText(args.get("action"), "action");
            String createdGuid = null;
            switch (action) {
                case "RENAME_RESOURCE" -> {
                    final String resourceGuid = requireText(args.get("resourceGuid"), "resourceGuid");
                    final String newName = requireText(
                            args.get("newName") != null ? args.get("newName") : args.get("name"), "newName");
                    document.renameResource(resourceGuid, newName);
                }
                case "RELINK_RESOURCE" -> {
                    final String resourceGuid = requireText(args.get("resourceGuid"), "resourceGuid");
                    final String grantId = requireText(args.get("grantId"), "grantId");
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
                    final String parentGroupGuid = optionalText(args.get("parentGroupGuid"));
                    final String name = requireText(args.get("name"), "name");
                    final int index = args.get("index") == null ? -1 : requireInt(args.get("index"), "index");
                    final AnimationResourceGroup created = document.createResourceGroup(parentGroupGuid, name, index);
                    createdGuid = created.guid();
                }
                case "RENAME_GROUP" -> {
                    final String groupGuid = requireText(args.get("groupGuid"), "groupGuid");
                    final String newName = requireText(
                            args.get("newName") != null ? args.get("newName") : args.get("name"), "newName");
                    document.renameResourceGroup(groupGuid, newName);
                }
                case "MOVE_ENTRY" -> {
                    final String entryGuid = requireText(args.get("entryGuid"), "entryGuid");
                    final String targetGroupGuid = optionalText(args.get("targetGroupGuid"));
                    final int index = args.get("index") == null ? -1 : requireInt(args.get("index"), "index");
                    document.moveResourceEntry(entryGuid, targetGroupGuid, index);
                }
                case "REMOVE_GROUP" -> {
                    final String groupGuid = requireText(args.get("groupGuid"), "groupGuid");
                    document.removeResourceGroup(groupGuid);
                }
                default -> throw new IllegalArgumentException("Unsupported resource write action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, 1, createdGuid);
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
            final String sceneGuid = optionalText(args.get("sceneGuid"));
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

    private Map<String, Object> playback(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            switch (action) {
                case "getPlayhead" -> {}
                case "seek" -> scene.seekTo(requireInt(args.get("frame"), "frame"));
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
            final String mode = optionalText(args.get("mode"));
            if (mode == null || "evaluated".equals(mode)) {
                return execution.ui(() -> bakeEvaluated(args));
            }
            if ("physics".equals(mode)) {
                return auxHandler.bakePhysics(args);
            }
            if ("lipSync".equals(mode) || "eyeBlink".equals(mode)) {
                final boolean lipSync = "lipSync".equals(mode);
                return execution.ui(() -> auxHandler.bakeEffectToParameters(args, lipSync));
            }
            throw new IllegalArgumentException("Unsupported bake mode: " + mode);
        });
    }

    private Map<String, Object> bakeEvaluated(final Map<String, Object> args) {
        final AnimationDocument document = requireAnimationDocument();
        final AnimationScene scene = McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
        final AnimationAttribute attribute = McpAnimationProjection.resolveAttribute(
                scene, optionalText(args.get("trackGuid")), requireText(args.get("attributeGuid"), "attributeGuid"));
        final int fromFrame = requireInt(args.get("fromFrame"), "fromFrame");
        final int toFrame = requireInt(args.get("toFrame"), "toFrame");
        final int stepFrames = requireInt(args.get("stepFrames"), "stepFrames");
        final AnimationCurveType curveType = args.get("curveType") != null
                ? McpAnimationProjection.parseCurveType(args.get("curveType"))
                : scene.defaultCurveType();
        final int baked = attribute.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType);
        return writeResult(requireText(args.get("operationId"), "operationId"), "bake", baked, null);
    }

    private Map<String, Object> formRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track =
                    McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            final AnimationFormAnimation formAnim = track.formAnimation()
                    .orElseThrow(() ->
                            new IllegalArgumentException("Track does not support Form Animation: " + track.guid()));
            final AnimationFormScope scopeFilter =
                    args.get("scope") != null ? McpAnimationValueCodec.parseFormScope(args.get("scope")) : null;
            final String objectGuidFilter = optionalText(args.get("objectGuid"));
            final Integer sampleFrame =
                    args.get("sampleFrame") != null ? requireInt(args.get("sampleFrame"), "sampleFrame") : null;
            final boolean includeLegacyPoints = McpDomainSupport.optionalBoolean(args, "includeLegacyPoints", false);
            final List<AnimationFormObjectSnapshot> snapshots = formAnim.readObjectSnapshots(
                    Optional.ofNullable(scopeFilter),
                    Optional.ofNullable(objectGuidFilter),
                    Optional.ofNullable(sampleFrame));
            final List<Map<String, Object>> projectedTracks = new ArrayList<>(snapshots.size());
            for (AnimationFormObjectSnapshot snapshot : snapshots) {
                projectedTracks.add(McpAnimationValueCodec.projectFormObjectTrack(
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
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track =
                    McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            if ("setFormEditEffect".equals(action)) {
                final AnimationFormEditEffect effect = new AnimationFormEditEffect(
                        requireBool(args.get("applyEditResult"), "applyEditResult"),
                        requireBool(args.get("localFormAnimation"), "localFormAnimation"),
                        requireBool(args.get("flattenView"), "flattenView"));
                track.setFormEditEffect(effect);
                return writeResult(requireText(args.get("operationId"), "operationId"), action, 1, null);
            }
            final AnimationFormAnimation formAnim = track.formAnimation()
                    .orElseThrow(() ->
                            new IllegalArgumentException("Track does not support Form Animation: " + track.guid()));
            final String objectGuid = requireText(args.get("objectGuid"), "objectGuid");
            final AnimationFormScope scope = McpAnimationValueCodec.parseFormScope(args.get("scope"));
            final int frame = requireInt(args.get("frame"), "frame");
            switch (action) {
                case "createFormKeyframe" -> {
                    final boolean copyPreviousForm = McpDomainSupport.optionalBoolean(args, "copyPreviousForm", true);
                    formAnim.createKeyframe(objectGuid, scope, frame, copyPreviousForm);
                }
                case "updateFormKeyframe" -> {
                    if (McpAnimationValueCodec.hasExtendedFormPatchArgs(args)) {
                        formAnim.updateKeyframe(objectGuid, scope, frame, McpAnimationValueCodec.parseFormPatch(args));
                    } else {
                        final List<AnimationFormPoint> points =
                                McpAnimationValueCodec.parseFormPoints(args.get("points"));
                        formAnim.updateKeyframePoints(objectGuid, scope, frame, points);
                    }
                }
                case "removeFormKeyframe" -> formAnim.removeKeyframe(objectGuid, scope, frame);
                case "resetFormKeyframe" -> formAnim.resetKeyframe(objectGuid, scope, frame);
                default -> throw new IllegalArgumentException("Unsupported form action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, 1, null);
        });
    }

    static boolean hasAssetBindingArgs(final Map<String, Object> args) {
        return args.get("assetGrantId") != null
                || args.get("textContent") != null
                || args.get("linkedSceneGuid") != null;
    }

    <T> T withTrackAssetBinding(
            final AnimationTrackKind kind,
            final Map<String, Object> args,
            final java.util.function.Function<AnimationTrackAssetBinding, T> consumer) {
        final String assetGrantId = optionalText(args.get("assetGrantId"));
        final Object rawTextContent = args.get("textContent");
        final String linkedSceneGuid = optionalText(args.get("linkedSceneGuid"));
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
            final String text = requireString(rawTextContent, "textContent");
            final Object rawTextStyle = args.get("textStyle");
            if (rawTextStyle != null) {
                return consumer.apply(AnimationTrackAssetBinding.ofText(text, parseTextStyle(rawTextStyle)));
            }
            return consumer.apply(AnimationTrackAssetBinding.ofText(text));
        }
        if (args.get("textStyle") != null) {
            throw new IllegalArgumentException("textStyle cannot be combined with assetGrantId or linkedSceneGuid");
        }
        return consumer.apply(AnimationTrackAssetBinding.ofScene(
                linkedSceneGuid, McpDomainSupport.optionalBoolean(args, "resetEffects", true)));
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
        final String text = requireText(raw, "curveMode");
        try {
            return PhysicsSettings.CurveMode.valueOf(text);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unsupported physics curveMode: " + text, failure);
        }
    }

    <R> Map<String, Object> executeTimelineEdit(
            final String tool,
            final Map<String, Object> args,
            final Function<Map<String, Object>, R> requestParser,
            final BiFunction<AnimationScene, R, Map<String, Object>> planRunner,
            final BiFunction<AnimationScene, R, Map<String, Object>> applyRunner) {
        final boolean dryRun;
        try {
            dryRun = optionalBoolean(args.get("dryRun"), false);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
        if (dryRun) {
            try {
                final AnimationDocument document = requireAnimationDocument();
                final AnimationScene scene =
                        McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                final R request = requestParser.apply(args);
                return McpWriteResults.envelope(planRunner.apply(scene, request));
            } catch (RuntimeException failure) {
                return error(errorCode(failure));
            }
        }
        return idempotentWrite(tool, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final R request = requestParser.apply(args);
            try {
                return McpWriteResults.envelope(applyRunner.apply(scene, request));
            } catch (AnimationTimelineEditException preflight) {
                return preflightError(preflight.issues());
            }
        });
    }

    Map<String, Object> idempotentWrite(
            final String tool,
            final Map<String, Object> args,
            final java.util.function.Supplier<Map<String, Object>> action) {
        final String session = McpRequestRegistry.currentSessionId();
        final String operationId;
        try {
            operationId = requireText(args.get("operationId"), "operationId");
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

    CubismFacade cubism() {
        return cubism;
    }

    McpExecutionBridge execution() {
        return execution;
    }

    AnimationDocument requireAnimationDocument() {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) throw new NoActiveDocumentException();
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) throw new NoAnimationDocumentException();
        return documents.get(0);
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
