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
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierHandlePair;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationIntervalCapabilities;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTrackRef;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTemplateRow;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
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
import java.util.OptionalDouble;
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

    private static final int MAX_RESULTS_PER_SESSION = 128;
    private static final Set<String> SOUND_EXTENSIONS = Set.of("wav", "mp3", "ogg", "m4a");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "bmp", "psd", "tga");
    private static final Set<String> MODEL_EXTENSIONS = Set.of("cmo3");
    private static final Set<String> MOC3_EXTENSIONS = Set.of("moc3");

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
                McpRegisteredTool.typed(
                        McpAnimationRetimePasteSupport.selectionRetimeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_selection_retime",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Atomically retimes an explicit multi-track selection of keyframes, markers, and user-data events in a single Undo transaction, with dryRun preview."))),
                        execution,
                        args -> McpAnimationRetimePasteSupport.handleSelectionRetime(this, args)),
                McpRegisteredTool.typed(
                        McpAnimationRetimePasteSupport.keyframePasteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                allReviewedVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_keyframe_paste",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                allReviewedVersions,
                                                "Atomically pastes keyframes with Bezier segments or easing presets at an offset, auto-creating or activating missing parameter attributes, with dryRun preview."))),
                        execution,
                        args -> McpAnimationRetimePasteSupport.handleKeyframePaste(this, args)),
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

    private static Map<String, Object> projectResourceGroup(final AnimationResourceGroup group) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("guid", group.guid());
        map.put("name", group.name());
        map.put("parentGroupGuid", group.parentGroupGuid().orElse(null));
        map.put("childEntryGuids", group.childEntryGuids());
        map.put("childGroupGuids", group.childGroupGuids());
        return map;
    }

    private static Map<String, Object> projectResourceEntry(final AnimationResourceEntry entry) {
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

    private static Map<String, Object> projectTrackRef(final AnimationResourceTrackRef ref) {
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
                scenes.add(projectScene(scene, includeKeyframes, includeFormAnimation, includeCapabilities));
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
            final String action = requireText(args.get("action"), "action");
            String createdGuid = null;
            switch (action) {
                case "rename" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .rename(requireText(args.get("name"), "name"));
                case "activate" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).activate();
                case "setDefaultCurveType" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDefaultCurveType(parseCurveType(args.get("curveType")));
                case "setDefaultPartCurveType" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDefaultPartCurveType(parseCurveType(args.get("curveType")));
                case "setLockMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLockMarker(requireBool(args.get("lockMarker"), "lockMarker"));
                case "setFreezeMode" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFreezeMode(requireBool(args.get("freezeMode"), "freezeMode"));
                case "setFreezePos" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFreezePos(requireInt(args.get("freezePos"), "freezePos"));
                case "setFixAspect" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFixAspect(requireBool(args.get("fixAspect"), "fixAspect"));
                case "setExportMotionFile" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setExportMotionFile(requireBool(args.get("exportMotionFile"), "exportMotionFile"));
                case "setLoopMotionEditAssist" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLoopMotionEditAssist(
                                    requireBool(args.get("loopMotionEditAssist"), "loopMotionEditAssist"));
                case "create" -> {
                    final AnimationScene created = document.createScene(requireText(args.get("name"), "name"));
                    if (args.get("startFrame") != null) {
                        created.setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                    }
                    if (args.get("durationFrames") != null) {
                        created.setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                    }
                    if (args.get("framesPerSecond") != null) {
                        created.setFramesPerSecond(
                                (float) requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                    }
                    createdGuid = created.guid();
                }
                case "duplicate" -> {
                    final AnimationScene source = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final String name = requireText(args.get("name"), "name");
                    createdGuid = document.duplicateScene(source.guid(), name).guid();
                }
                case "reorder" ->
                    document.reorderScene(
                            requireText(args.get("sceneGuid"), "sceneGuid"),
                            requireInt(args.get("targetIndex"), "targetIndex"));
                case "delete" -> document.deleteScene(requireText(args.get("sceneGuid"), "sceneGuid"));
                case "setTiming" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    boolean updated = false;
                    if (args.get("startFrame") != null) {
                        scene.setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                        updated = true;
                    }
                    if (args.get("durationFrames") != null) {
                        scene.setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                        updated = true;
                    }
                    if (args.get("framesPerSecond") != null) {
                        scene.setFramesPerSecond((float) requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException(
                                "setTiming requires at least one of startFrame, durationFrames, or framesPerSecond");
                    }
                }
                case "setCanvas" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    boolean updated = false;
                    if (args.get("width") != null) {
                        scene.setWidth(requireInt(args.get("width"), "width"));
                        updated = true;
                    }
                    if (args.get("height") != null) {
                        scene.setHeight(requireInt(args.get("height"), "height"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setCanvas requires at least one of width or height");
                    }
                }
                case "setLoopMotion" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLoopMotion(requireBool(args.get("loopMotion"), "loopMotion"));
                case "setWorkspaceRange" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setWorkspaceRange(
                                    requireInt(args.get("startFrame"), "startFrame"),
                                    requireInt(args.get("endFrame"), "endFrame"));
                case "setTag" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).setTag(optionalText(args.get("tag")));
                case "setMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setMarker(requireInt(args.get("frame"), "frame"), requireText(args.get("label"), "label"));
                case "removeMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeMarker(requireInt(args.get("frame"), "frame"));
                case "addGroupTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    createdGuid = scene.addGroupTrack(requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrackKind kind = parseTrackKind(args.get("trackKind"));
                    final String trackName = requireText(args.get("name"), "name");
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
                                        AnimationTrackAssetBinding.ofText("", parseTextStyle(args.get("textStyle"))))
                                .guid();
                    } else {
                        createdGuid = scene.addTrack(kind, trackName).guid();
                    }
                }
                case "removeTrack" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeTrack(requireText(args.get("trackGuid"), "trackGuid"));
                case "reorderTrack" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .reorderTrack(
                                    requireText(args.get("trackGuid"), "trackGuid"),
                                    requireInt(args.get("targetIndex"), "targetIndex"));
                case "setTrackProperties" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    boolean updated = false;
                    if (args.get("name") != null) {
                        track.setName(requireText(args.get("name"), "name"));
                        updated = true;
                    }
                    if (args.get("startFrame") != null) {
                        track.setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                        updated = true;
                    }
                    if (args.get("durationFrames") != null) {
                        track.setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                        updated = true;
                    }
                    if (args.get("visible") != null) {
                        track.setVisible(requireBool(args.get("visible"), "visible"));
                        updated = true;
                    }
                    if (args.get("editable") != null) {
                        track.setEditable(requireBool(args.get("editable"), "editable"));
                        updated = true;
                    }
                    if (args.get("muted") != null) {
                        track.setMuted(requireBool(args.get("muted"), "muted"));
                        updated = true;
                    }
                    if (args.get("repeat") != null) {
                        track.setRepeat(requireBool(args.get("repeat"), "repeat"));
                        updated = true;
                    }
                    if (args.get("guide") != null) {
                        track.setGuide(requireBool(args.get("guide"), "guide"));
                        updated = true;
                    }
                    if (args.get("soloSwitch") != null) {
                        track.setSoloSwitch(requireBool(args.get("soloSwitch"), "soloSwitch"));
                        updated = true;
                    }
                    if (args.get("internalOffset") != null) {
                        track.setInternalOffset(requireInt(args.get("internalOffset"), "internalOffset"));
                        updated = true;
                    }
                    if (args.get("originPoint") != null) {
                        track.setOriginPoint(parseOriginPoint(args.get("originPoint")));
                        updated = true;
                    }
                    if (args.get("textStyle") != null) {
                        track.setTextStyle(parseTextStyle(args.get("textStyle")));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setTrackProperties requires at least one track property");
                    }
                }
                case "addChildGroup" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    createdGuid = track.addChildGroup(requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addChildTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    final AnimationTrackKind childKind = parseTrackKind(args.get("trackKind"));
                    final String childName = requireText(args.get("name"), "name");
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
                                        AnimationTrackAssetBinding.ofText("", parseTextStyle(args.get("textStyle"))))
                                .guid();
                    } else {
                        createdGuid = track.addChildTrack(childKind, childName).guid();
                    }
                }
                case "bindTrackAsset" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    withTrackAssetBinding(track.kind(), args, binding -> {
                        track.bindAsset(binding);
                        return null;
                    });
                }
                case "setTrackUserDataEvent" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.setUserDataEvent(
                            requireInt(args.get("frame"), "frame"), requireString(args.get("value"), "value"));
                }
                case "removeTrackUserDataEvent" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeUserDataEvent(requireInt(args.get("frame"), "frame"));
                }
                case "moveChildTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.moveChild(
                            requireText(args.get("childTrackGuid"), "childTrackGuid"),
                            requireInt(args.get("targetIndex"), "targetIndex"));
                }
                case "removeChildTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeChild(requireText(args.get("childTrackGuid"), "childTrackGuid"));
                }
                case "setSceneTrackSettings" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    final Boolean workAreaReferenced = args.get("workAreaReferenced") == null
                            ? null
                            : requireBool(args.get("workAreaReferenced"), "workAreaReferenced");
                    final Boolean timeRemapped = args.get("timeRemapped") == null
                            ? null
                            : requireBool(args.get("timeRemapped"), "timeRemapped");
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
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.setTextStyle(parseTextStyle(args.get("textStyle")));
                }
                default -> throw new IllegalArgumentException("Unsupported scene action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, null, createdGuid);
        });
    }

    private Map<String, Object> keyframeBatchWrite(final Map<String, Object> args) {
        return idempotentWrite(KEYFRAME_BATCH_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final ParsedBatch parsedBatch = parseBatchOperations(scene, args.get("operations"));
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operationId", requireText(args.get("operationId"), "operationId"));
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

    private record ParsedBatch(
            List<AnimationKeyframeBatchOperation> operations,
            List<String> closedAttributes,
            List<Map<String, Object>> skippedAttributes,
            boolean hasCloseLoop) {}

    private static ParsedBatch parseBatchOperations(final AnimationScene scene, final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("operations must be an array");
        }
        if (list.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            throw new IllegalArgumentException("operations size (" + list.size() + ") exceeds maximum of "
                    + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
        }
        final List<AnimationKeyframeBatchOperation> parsed = new ArrayList<>(list.size());
        final List<String> closedAttributes = new ArrayList<>();
        final List<Map<String, Object>> skippedAttributes = new ArrayList<>();
        boolean hasCloseLoop = false;
        int materializedBudget = 0;
        for (int i = 0; i < list.size(); i++) {
            final Object entry = list.get(i);
            if (!(entry instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("operations[" + i + "] must be an object");
            }
            final String action = requireText(map.get("action"), "operations[" + i + "].action");
            final String attributeGuid = requireText(map.get("attributeGuid"), "operations[" + i + "].attributeGuid");
            switch (action) {
                case "setScalar" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final double value = requireDouble(map.get("value"), "operations[" + i + "].value");
                    final Optional<AnimationCurveType> curveType = map.get("curveType") == null
                            ? Optional.empty()
                            : Optional.of(parseCurveType(map.get("curveType")));
                    parsed.add(new AnimationKeyframeBatchOperation.SetScalar(attributeGuid, frame, value, curveType));
                }
                case "setPoint" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final float x = (float) requireDouble(map.get("x"), "operations[" + i + "].x");
                    final float y = (float) requireDouble(map.get("y"), "operations[" + i + "].y");
                    parsed.add(new AnimationKeyframeBatchOperation.SetPoint(attributeGuid, frame, x, y));
                }
                case "remove" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    parsed.add(new AnimationKeyframeBatchOperation.RemoveKeyframe(attributeGuid, frame));
                }
                case "setCurveType" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final AnimationCurveType curveType = parseCurveType(map.get("curveType"));
                    parsed.add(new AnimationKeyframeBatchOperation.SetCurveType(attributeGuid, frame, curveType));
                }
                case "setBezierHandles" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final AnimationBezierHandle inHandle = optionalHandle(map.get("inHandle"));
                    final AnimationBezierHandle outHandle = optionalHandle(map.get("outHandle"));
                    parsed.add(new AnimationKeyframeBatchOperation.SetBezierHandles(
                            attributeGuid, frame, Optional.ofNullable(inHandle), Optional.ofNullable(outHandle)));
                }
                case "setForceFixSmoothHandle" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final boolean forceFixSmoothHandle =
                            requireBool(map.get("forceFixSmoothHandle"), "operations[" + i + "].forceFixSmoothHandle");
                    parsed.add(new AnimationKeyframeBatchOperation.SetForceFixSmoothHandle(
                            attributeGuid, frame, forceFixSmoothHandle));
                }
                case "applyEasingPreset" -> {
                    final int startFrame = requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    final AnimationEasingPreset preset = parseEasingPreset(map.get("preset"));
                    final AnimationBezierHandlePair preview = preset.mapHandles(startFrame, 0.0, endFrame, 1.0);
                    if (preview.outHandle().frame() < startFrame
                            || preview.outHandle().frame() > endFrame
                            || preview.inHandle().frame() < startFrame
                            || preview.inHandle().frame() > endFrame) {
                        throw new IllegalArgumentException("Out-of-bounds easing handles for preset: " + preset);
                    }
                    materializedBudget++;
                    parsed.add(new AnimationKeyframeBatchOperation.ApplyEasingPreset(
                            attributeGuid, startFrame, endFrame, preset));
                }
                case "tidyHandles" -> {
                    final int startFrame = requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    materializedBudget++;
                    parsed.add(new AnimationKeyframeBatchOperation.TidyHandles(attributeGuid, startFrame, endFrame));
                }
                case "applyFrameStep" -> {
                    final int startFrame = requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    final int stepFrames = requireInt(map.get("stepFrames"), "operations[" + i + "].stepFrames");
                    materializedBudget += AnimationCurveTools.frameStepSampleCount(startFrame, endFrame, stepFrames);
                    parsed.add(new AnimationKeyframeBatchOperation.ApplyFrameStep(
                            attributeGuid, startFrame, endFrame, stepFrames));
                }
                case "closeLoop" -> {
                    hasCloseLoop = true;
                    final int startFrame = map.get("startFrame") == null
                            ? scene.startFrame()
                            : requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = map.get("endFrame") == null
                            ? scene.startFrame() + scene.durationFrames()
                            : requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    if (endFrame <= startFrame) {
                        throw new IllegalArgumentException(
                                "endFrame (" + endFrame + ") must be greater than startFrame (" + startFrame + ")");
                    }
                    final AnimationCurveTools.LoopAnchor anchor = map.get("anchor") == null
                            ? AnimationCurveTools.LoopAnchor.MATCH_START
                            : parseLoopAnchor(map.get("anchor"));
                    final boolean alignTangents = map.get("alignTangents") == null
                            || requireBool(map.get("alignTangents"), "operations[" + i + "].alignTangents");
                    if ("*".equals(attributeGuid)) {
                        materializedBudget += expandWildcardCloseLoop(
                                scene.tracks(),
                                startFrame,
                                endFrame,
                                anchor,
                                alignTangents,
                                parsed,
                                closedAttributes,
                                skippedAttributes);
                    } else {
                        materializedBudget += 2;
                        parsed.add(new AnimationKeyframeBatchOperation.CloseLoop(
                                attributeGuid, startFrame, endFrame, anchor, alignTangents));
                        closedAttributes.add(attributeGuid);
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported batch keyframe action: " + action);
            }
            if (parsed.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                throw new IllegalArgumentException("expanded operations size (" + parsed.size()
                        + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
            }
            if (materializedBudget > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                throw new IllegalArgumentException("materialized keyframe budget (" + materializedBudget
                        + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
            }
        }
        return new ParsedBatch(
                List.copyOf(parsed), List.copyOf(closedAttributes), List.copyOf(skippedAttributes), hasCloseLoop);
    }

    private static int expandWildcardCloseLoop(
            final List<AnimationTrack> tracks,
            final int sceneStartFrame,
            final int sceneEndFrame,
            final AnimationCurveTools.LoopAnchor anchor,
            final boolean alignTangents,
            final List<AnimationKeyframeBatchOperation> parsed,
            final List<String> closedAttributes,
            final List<Map<String, Object>> skippedAttributes) {
        int addedBudget = 0;
        for (final AnimationTrack track : tracks) {
            if (track.kind() == AnimationTrackKind.SOUND) {
                for (final AnimationAttribute attr : track.attributes()) {
                    skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "SOUND_TRACK"));
                }
            } else {
                final int localStart = sceneStartFrame - track.startFrame();
                final int localEnd = sceneEndFrame - track.startFrame();
                for (final AnimationAttribute attr : track.attributes()) {
                    if (!attr.editable()) {
                        skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "NOT_EDITABLE"));
                        continue;
                    }
                    if (attr.kind() == AnimationAttributeKind.OTHER) {
                        skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "UNSUPPORTED_KIND"));
                        continue;
                    }
                    if (attr.keyframes().isEmpty()) {
                        skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "NO_KEYFRAMES"));
                        continue;
                    }
                    parsed.add(new AnimationKeyframeBatchOperation.CloseLoop(
                            attr.guid(), localStart, localEnd, anchor, alignTangents));
                    closedAttributes.add(attr.guid());
                    addedBudget += 2;
                }
            }
            addedBudget += expandWildcardCloseLoop(
                    track.children(),
                    sceneStartFrame,
                    sceneEndFrame,
                    anchor,
                    alignTangents,
                    parsed,
                    closedAttributes,
                    skippedAttributes);
        }
        return addedBudget;
    }

    private static AnimationCurveTools.LoopAnchor parseLoopAnchor(final Object raw) {
        final String name = requireText(raw, "anchor");
        try {
            return AnimationCurveTools.LoopAnchor.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid loop anchor: " + name, failure);
        }
    }

    private static AnimationEasingPreset parseEasingPreset(final Object raw) {
        final String name = requireText(raw, "preset");
        try {
            return AnimationEasingPreset.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid easing preset: " + name, failure);
        }
    }

    private Map<String, Object> keyframeWrite(final Map<String, Object> args) {
        return idempotentWrite(KEYFRAME_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final String trackGuid = optionalText(args.get("trackGuid"));
            final AnimationAttribute attribute =
                    resolveAttribute(scene, trackGuid, requireText(args.get("attributeGuid"), "attributeGuid"));
            Integer affected = null;
            switch (action) {
                case "setScalar" -> {
                    final int frame = requireInt(args.get("frame"), "frame");
                    final double value = requireDouble(args.get("value"), "value");
                    if (args.get("curveType") != null) {
                        attribute.setKeyframe(frame, value, parseCurveType(args.get("curveType")));
                    } else {
                        attribute.setKeyframe(frame, value);
                    }
                    affected = 1;
                }
                case "setPoint" -> {
                    attribute.setKeyframe(
                            requireInt(args.get("frame"), "frame"), (float) requireDouble(args.get("x"), "x"), (float)
                                    requireDouble(args.get("y"), "y"));
                    affected = 1;
                }
                case "remove" -> {
                    attribute.removeKeyframe(requireInt(args.get("frame"), "frame"));
                    affected = 1;
                }
                case "offset" -> affected = attribute.offsetKeyframes(requireInt(args.get("frameDelta"), "frameDelta"));
                case "scaleTimes" ->
                    affected = attribute.scaleKeyframeTimes(
                            requireDouble(args.get("factor"), "factor"),
                            requireInt(args.get("originFrame"), "originFrame"));
                case "quantize" ->
                    affected = attribute.quantizeKeyframes(requireInt(args.get("stepFrames"), "stepFrames"));
                case "copyFrom" -> {
                    final AnimationAttribute source = resolveAttribute(
                            scene, null, requireText(args.get("sourceAttributeGuid"), "sourceAttributeGuid"));
                    affected = attribute.copyKeyframesFrom(source, Boolean.TRUE.equals(args.get("replace")));
                }
                case "applyCurveType" -> {
                    final AnimationCurveType curveType = parseCurveType(args.get("curveType"));
                    if (args.get("fromFrame") != null || args.get("toFrame") != null) {
                        affected = attribute.applyCurveType(
                                curveType,
                                requireInt(args.get("fromFrame"), "fromFrame"),
                                requireInt(args.get("toFrame"), "toFrame"));
                    } else {
                        affected = attribute.applyCurveType(curveType);
                    }
                }
                case "setBezierHandles" -> {
                    final int frame = requireInt(args.get("frame"), "frame");
                    final AnimationBezierHandle inHandle = optionalHandle(args.get("inHandle"));
                    final AnimationBezierHandle outHandle = optionalHandle(args.get("outHandle"));
                    attribute.setBezierHandles(frame, inHandle, outHandle);
                    affected = 1;
                }
                case "setInHandle" -> {
                    attribute.setInHandle(
                            requireInt(args.get("frame"), "frame"), requireHandle(args.get("inHandle"), "inHandle"));
                    affected = 1;
                }
                case "setOutHandle" -> {
                    attribute.setOutHandle(
                            requireInt(args.get("frame"), "frame"), requireHandle(args.get("outHandle"), "outHandle"));
                    affected = 1;
                }
                case "setForceFixSmoothHandle" -> {
                    attribute.setForceFixSmoothHandle(
                            requireInt(args.get("frame"), "frame"),
                            requireBool(args.get("forceFixSmoothHandle"), "forceFixSmoothHandle"));
                    affected = 1;
                }
                case "record" -> {
                    final AnimationCurveType curveType = args.get("curveType") != null
                            ? parseCurveType(args.get("curveType"))
                            : scene.defaultCurveType();
                    attribute.recordKeyframe(requireInt(args.get("frame"), "frame"), curveType);
                    affected = 1;
                }
                case "setAttributeProperties" -> {
                    boolean updated = false;
                    if (args.get("active") != null) {
                        attribute.setActive(requireBool(args.get("active"), "active"));
                        updated = true;
                    }
                    if (args.get("editable") != null) {
                        attribute.setEditable(requireBool(args.get("editable"), "editable"));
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
                    final OptionalInt inMillis =
                            hasIn ? optionalNullableInt(args.get("fadeInMillis"), "fadeInMillis") : OptionalInt.empty();
                    final OptionalInt outMillis = hasOut
                            ? optionalNullableInt(args.get("fadeOutMillis"), "fadeOutMillis")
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
            return writeResult(requireText(args.get("operationId"), "operationId"), action, affected, null);
        });
    }

    private Map<String, Object> playback(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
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
                return bakePhysics(args);
            }
            throw new IllegalArgumentException("Unsupported bake mode: " + mode);
        });
    }

    private Map<String, Object> bakeEvaluated(final Map<String, Object> args) {
        final AnimationDocument document = requireAnimationDocument();
        final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
        final AnimationAttribute attribute = resolveAttribute(
                scene, optionalText(args.get("trackGuid")), requireText(args.get("attributeGuid"), "attributeGuid"));
        final int fromFrame = requireInt(args.get("fromFrame"), "fromFrame");
        final int toFrame = requireInt(args.get("toFrame"), "toFrame");
        final int stepFrames = requireInt(args.get("stepFrames"), "stepFrames");
        final AnimationCurveType curveType =
                args.get("curveType") != null ? parseCurveType(args.get("curveType")) : scene.defaultCurveType();
        final int baked = attribute.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType);
        return writeResult(requireText(args.get("operationId"), "operationId"), "bake", baked, null);
    }

    private Map<String, Object> formRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            final AnimationFormAnimation formAnim = track.formAnimation()
                    .orElseThrow(() ->
                            new IllegalArgumentException("Track does not support Form Animation: " + track.guid()));
            final AnimationFormScope scopeFilter = args.get("scope") != null ? parseFormScope(args.get("scope")) : null;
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
                projectedTracks.add(projectFormObjectTrack(snapshot, sampleFrame != null, includeLegacyPoints));
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", track.guid());
            out.put(
                    "formEditEffect",
                    track.formEditEffect()
                            .map(McpAnimationDomain::projectFormEdit)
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
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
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
            final AnimationFormScope scope = parseFormScope(args.get("scope"));
            final int frame = requireInt(args.get("frame"), "frame");
            switch (action) {
                case "createFormKeyframe" -> {
                    final boolean copyPreviousForm = !Boolean.FALSE.equals(args.get("copyPreviousForm"));
                    formAnim.createKeyframe(objectGuid, scope, frame, copyPreviousForm);
                }
                case "updateFormKeyframe" -> {
                    if (hasExtendedFormPatchArgs(args)) {
                        formAnim.updateKeyframe(objectGuid, scope, frame, parseFormPatch(args));
                    } else {
                        final List<AnimationFormPoint> points = parseFormPoints(args.get("points"));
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

    private static boolean hasAssetBindingArgs(final Map<String, Object> args) {
        return args.get("assetGrantId") != null
                || args.get("textContent") != null
                || args.get("linkedSceneGuid") != null;
    }

    private <T> T withTrackAssetBinding(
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
            final Set<String> allowedExtensions = allowedExtensionsForTrackKind(kind);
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

    private static Set<String> allowedExtensionsForTrackKind(final AnimationTrackKind kind) {
        return switch (kind) {
            case SOUND -> SOUND_EXTENSIONS;
            case IMAGE, GUIDE_IMAGE -> IMAGE_EXTENSIONS;
            case LIVE2D_MODEL -> MODEL_EXTENSIONS;
            case MOC3 -> MOC3_EXTENSIONS;
            default -> throw new IllegalArgumentException("Track kind " + kind + " does not accept a file grant");
        };
    }

    private static AnimationFormScope parseFormScope(final Object raw) {
        final String name = requireText(raw, "scope");
        try {
            return AnimationFormScope.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid scope: " + name, failure);
        }
    }

    private static List<AnimationFormPoint> parseFormPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("points must be a non-empty array");
        }
        final List<AnimationFormPoint> points = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("points entry must be an object");
            }
            final float x = (float) requireDouble(map.get("x"), "point.x");
            final float y = (float) requireDouble(map.get("y"), "point.y");
            points.add(new AnimationFormPoint(x, y));
        }
        return points;
    }

    private static Map<String, Object> projectFormObjectTrack(
            final AnimationFormObjectSnapshot snapshot,
            final boolean includeSampledInterpolation,
            final boolean includeLegacyPoints) {
        final AnimationFormObjectTrack track = snapshot.track();
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("objectGuid", track.objectGuid());
        out.put("objectName", track.objectName());
        out.put("scope", track.scope().name());
        out.put("parentDeformerGuid", track.parentDeformerGuid().orElse(null));
        out.put("topologyMatched", track.topologyMatched().orElse(null));
        out.put(
                "keyframes",
                track.keyframes().stream()
                        .map(kf -> projectFormKeyframe(kf, includeLegacyPoints))
                        .toList());
        out.put(
                "timeRemapping",
                snapshot.timeRemappingAttribute()
                        .map(attr -> projectAttribute(attr, true, false))
                        .orElse(null));
        if (includeSampledInterpolation) {
            final Map<String, Object> projectedState = snapshot.interpolatedFormState()
                    .map(McpAnimationDomain::projectFormState)
                    .orElse(null);
            if (includeLegacyPoints) {
                out.put("interpolatedForm", projectedState != null ? projectedState.get("points") : null);
            }
            out.put("interpolatedFormState", projectedState);
        }
        return out;
    }

    private static Map<String, Object> projectFormKeyframe(
            final AnimationFormKeyframe keyframe, final boolean includeLegacyPoints) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("frame", keyframe.frame());
        final Map<String, Object> targetStateMap =
                keyframe.targetState().map(McpAnimationDomain::projectFormState).orElse(null);
        final Map<String, Object> originalStateMap = keyframe.originalState()
                .map(McpAnimationDomain::projectFormState)
                .orElse(null);
        if (includeLegacyPoints) {
            out.put(
                    "points",
                    targetStateMap != null ? targetStateMap.get("points") : projectFormPoints(keyframe.points()));
            out.put(
                    "originalPoints",
                    originalStateMap != null
                            ? originalStateMap.get("points")
                            : projectFormPoints(keyframe.originalPoints()));
        }
        if (targetStateMap != null) {
            out.put("targetState", targetStateMap);
        }
        if (originalStateMap != null) {
            out.put("originalState", originalStateMap);
        }
        return out;
    }

    private static Map<String, Object> projectFormState(final AnimationFormState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("points", projectFormPoints(state.points()));
        state.drawOrder().ifPresent(value -> out.put("drawOrder", value));
        state.opacity().ifPresent(value -> out.put("opacity", value));
        state.multiplyColor().ifPresent(value -> out.put("multiplyColor", projectFormColor(value)));
        state.screenColor().ifPresent(value -> out.put("screenColor", projectFormColor(value)));
        state.rotation().ifPresent(value -> out.put("rotation", projectRotationDeformerForm(value)));
        state.artPathPoints().ifPresent(value -> out.put("artPathPoints", projectArtPathPoints(value)));
        return out;
    }

    private static Map<String, Object> projectFormColor(final Color color) {
        return Map.of("red", color.red(), "green", color.green(), "blue", color.blue(), "alpha", color.alpha());
    }

    private static Map<String, Object> projectRotationDeformerForm(final RotationDeformerForm rotation) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("angle", rotation.angle());
        out.put("originX", rotation.originX());
        out.put("originY", rotation.originY());
        out.put("scale", rotation.scale());
        out.put("reflectedX", rotation.reflectedX());
        out.put("reflectedY", rotation.reflectedY());
        return out;
    }

    private static List<Map<String, Object>> projectArtPathPoints(final List<ArtPathPoint> points) {
        return points.stream()
                .map(pt -> {
                    final Map<String, Object> entry = new LinkedHashMap<>();
                    pt.pointId().ifPresent(id -> entry.put("pointId", id));
                    entry.put("x", pt.position().x());
                    entry.put("y", pt.position().y());
                    entry.put("width", pt.width());
                    entry.put("opacity", pt.opacity());
                    entry.put("color", projectFormColor(pt.color()));
                    entry.put("corner", pt.corner());
                    return entry;
                })
                .toList();
    }

    private static boolean hasExtendedFormPatchArgs(final Map<String, Object> args) {
        return args.get("drawOrder") != null
                || args.get("opacity") != null
                || args.get("multiplyColor") != null
                || args.get("screenColor") != null
                || args.get("rotation") != null
                || args.get("artPathPoints") != null;
    }

    private static AnimationFormPatch parseFormPatch(final Map<String, Object> args) {
        final AnimationFormPatch.Builder builder = AnimationFormPatch.builder();
        if (args.get("points") != null) {
            builder.points(parseFormPoints(args.get("points")));
        }
        if (args.get("drawOrder") != null) {
            builder.drawOrder(requireInt(args.get("drawOrder"), "drawOrder"));
        }
        if (args.get("opacity") != null) {
            builder.opacity((float) requireDouble(args.get("opacity"), "opacity"));
        }
        if (args.get("multiplyColor") != null) {
            builder.multiplyColor(parseFormColor(args.get("multiplyColor"), "multiplyColor"));
        }
        if (args.get("screenColor") != null) {
            builder.screenColor(parseFormColor(args.get("screenColor"), "screenColor"));
        }
        if (args.get("rotation") != null) {
            builder.rotation(parseRotationDeformerForm(args.get("rotation")));
        }
        if (args.get("artPathPoints") != null) {
            builder.artPathPoints(parseArtPathPoints(args.get("artPathPoints")));
        }
        return builder.build();
    }

    private static Color parseFormColor(final Object raw, final String fieldName) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(fieldName + " must be an object");
        }
        final float red = (float) requireDouble(map.get("red"), fieldName + ".red");
        final float green = (float) requireDouble(map.get("green"), fieldName + ".green");
        final float blue = (float) requireDouble(map.get("blue"), fieldName + ".blue");
        final float alpha =
                map.get("alpha") != null ? (float) requireDouble(map.get("alpha"), fieldName + ".alpha") : 1.0f;
        return new Color(red, green, blue, alpha);
    }

    private static RotationDeformerForm parseRotationDeformerForm(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("rotation must be an object");
        }
        return new RotationDeformerForm(
                (float) requireDouble(map.get("angle"), "rotation.angle"),
                (float) requireDouble(map.get("originX"), "rotation.originX"),
                (float) requireDouble(map.get("originY"), "rotation.originY"),
                (float) requireDouble(map.get("scale"), "rotation.scale"),
                requireBool(map.get("reflectedX"), "rotation.reflectedX"),
                requireBool(map.get("reflectedY"), "rotation.reflectedY"));
    }

    private static List<ArtPathPoint> parseArtPathPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("artPathPoints must be a non-empty array");
        }
        final List<ArtPathPoint> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("artPathPoints entry must be an object");
            }
            final Optional<String> pointId = Optional.ofNullable(optionalText(map.get("pointId")));
            final float x = (float) requireDouble(map.get("x"), "artPathPoint.x");
            final float y = (float) requireDouble(map.get("y"), "artPathPoint.y");
            final float width = (float) requireDouble(map.get("width"), "artPathPoint.width");
            final float opacity = (float) requireDouble(map.get("opacity"), "artPathPoint.opacity");
            final Color color = map.get("color") != null
                    ? parseFormColor(map.get("color"), "artPathPoint.color")
                    : ArtPathPoint.DEFAULT_COLOR;
            final boolean corner = Boolean.TRUE.equals(map.get("corner"));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return result;
    }

    private static List<Map<String, Object>> projectFormPoints(final List<AnimationFormPoint> points) {
        return points.stream()
                .map(pt -> Map.<String, Object>of("x", pt.x(), "y", pt.y()))
                .toList();
    }

    private Map<String, Object> bakePhysics(final Map<String, Object> args) {
        final String operationId = requireText(args.get("operationId"), "operationId");
        final String requestedAnimName = optionalText(args.get("animationName"));
        final String requestedSceneGuid = optionalText(args.get("sceneGuid"));
        final String requestedTrackGuid = optionalText(args.get("trackGuid"));
        final Optional<Integer> startFrame = args.get("fromFrame") != null
                ? Optional.of(requireInt(args.get("fromFrame"), "fromFrame"))
                : Optional.empty();
        final Optional<Integer> endFrame = args.get("toFrame") != null
                ? Optional.of(requireInt(args.get("toFrame"), "toFrame"))
                : Optional.empty();
        final Set<String> groupIds =
                new LinkedHashSet<>(parseStringList(args.get("physicsGroupIds"), "physicsGroupIds"));
        final Set<ParameterId> outputParamIds = new LinkedHashSet<>();
        for (final String paramId : parseStringList(args.get("outputParameterIds"), "outputParameterIds")) {
            outputParamIds.add(new ParameterId(paramId));
        }
        final Optional<Double> physicsFps = args.get("physicsFps") != null
                ? Optional.of(requireDouble(args.get("physicsFps"), "physicsFps"))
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
            final AnimationScene scene = resolveScene(document, requestedSceneGuid);
            final AnimationTrack track = requestedTrackGuid != null
                    ? resolveTrack(scene, requestedTrackGuid)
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

    private static Optional<AnimationTrack> findFirstModelTrack(final List<AnimationTrack> tracks) {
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

    private static List<String> parseStringList(final Object raw, final String field) {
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

    private static PhysicsSettings.CurveMode parsePhysicsCurveMode(final Object raw) {
        final String text = requireText(raw, "curveMode");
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

    AnimationDocument requireAnimationDocument() {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) {
            throw new NoActiveDocumentException();
        }
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoAnimationDocumentException();
        }
        return documents.get(0);
    }

    AnimationScene resolveScene(final AnimationDocument document, final String sceneGuid) {
        final List<AnimationScene> scenes = document.scenes();
        if (sceneGuid != null) {
            for (AnimationScene scene : scenes) {
                if (sceneGuid.equals(scene.guid())) {
                    return scene;
                }
            }
            throw new NoSuchElementException("Animation scene not found: " + sceneGuid);
        }
        for (AnimationScene scene : scenes) {
            if (scene.current()) {
                return scene;
            }
        }
        if (!scenes.isEmpty()) {
            return scenes.get(0);
        }
        throw new NoSuchElementException("Animation document has no scenes");
    }

    private static AnimationTrack resolveTrack(final AnimationScene scene, final String trackGuid) {
        final AnimationTrack found = findTrack(scene.tracks(), trackGuid);
        if (found == null) {
            throw new NoSuchElementException("Animation track not found: " + trackGuid);
        }
        return found;
    }

    private static AnimationTrack findTrack(final List<AnimationTrack> tracks, final String trackGuid) {
        for (AnimationTrack track : tracks) {
            if (trackGuid.equals(track.guid())) {
                return track;
            }
            final AnimationTrack nested = findTrack(track.children(), trackGuid);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static AnimationAttribute resolveAttribute(
            final AnimationScene scene, final String trackGuid, final String attributeGuid) {
        final List<AnimationTrack> searchRoots =
                trackGuid != null ? List.of(resolveTrack(scene, trackGuid)) : scene.tracks();
        final AnimationAttribute found = findAttribute(searchRoots, attributeGuid);
        if (found == null) {
            throw new NoSuchElementException("Animation attribute not found: " + attributeGuid);
        }
        return found;
    }

    private static AnimationAttribute findAttribute(final List<AnimationTrack> tracks, final String attributeGuid) {
        for (AnimationTrack track : tracks) {
            for (AnimationAttribute attribute : track.attributes()) {
                if (attributeGuid.equals(attribute.guid())) {
                    return attribute;
                }
            }
            final Optional<AnimationFormAnimation> formAnim = track.formAnimation();
            if (formAnim.isPresent()) {
                final AnimationFormAnimation fa = formAnim.get();
                for (AnimationFormObjectTrack objectTrack : fa.tracks()) {
                    final Optional<AnimationAttribute> timeRemap =
                            fa.timeRemappingAttribute(objectTrack.objectGuid(), objectTrack.scope());
                    if (timeRemap.isPresent()
                            && attributeGuid.equals(timeRemap.get().guid())) {
                        return timeRemap.get();
                    }
                }
            }
            final AnimationAttribute nested = findAttribute(track.children(), attributeGuid);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static Map<String, Object> projectScene(
            final AnimationScene scene,
            final boolean includeKeyframes,
            final boolean includeFormAnimation,
            final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("guid", scene.guid());
        out.put("name", scene.name());
        out.put("current", scene.current());
        out.put("tag", scene.tag().orElse(null));
        final Map<String, String> markers = new LinkedHashMap<>();
        scene.markers().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> markers.put(String.valueOf(entry.getKey()), entry.getValue()));
        out.put("markers", markers);
        out.put("startFrame", scene.startFrame());
        out.put("durationFrames", scene.durationFrames());
        out.put("framesPerSecond", scene.framesPerSecond());
        out.put("width", scene.width());
        out.put("height", scene.height());
        out.put("loopMotion", scene.loopMotion());
        out.put("workspaceStartFrame", scene.workspaceStartFrame());
        out.put("workspaceEndFrame", scene.workspaceEndFrame());
        out.put("playheadFrame", scene.playheadFrame());
        out.put("defaultCurveType", scene.defaultCurveType().name());
        out.put("defaultPartCurveType", scene.defaultPartCurveType().name());
        out.put("lockMarker", scene.lockMarker());
        out.put("freezeMode", scene.freezeMode());
        out.put("freezePos", scene.freezePos());
        out.put("fixAspect", scene.fixAspect());
        out.put("exportMotionFile", scene.exportMotionFile());
        Boolean loopMotionEditAssist;
        try {
            loopMotionEditAssist = scene.loopMotionEditAssist();
        } catch (final UnsupportedOperationException unavailable) {
            loopMotionEditAssist = null;
        }
        out.put("loopMotionEditAssist", loopMotionEditAssist);
        out.put(
                "tracks",
                scene.tracks().stream()
                        .map(track -> projectTrack(track, includeKeyframes, includeFormAnimation, includeCapabilities))
                        .toList());
        return out;
    }

    private static Map<String, Object> projectSceneTrackSettings(final AnimationSceneTrackSettings settings) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("workAreaReferenced", settings.workAreaReferenced());
        out.put("timeRemapped", settings.timeRemapped());
        out.put("resourceSceneStartFrame", settings.resourceSceneStartFrame());
        out.put("resourceSceneEndFrame", settings.resourceSceneEndFrame());
        out.put("resourceSceneDuration", settings.resourceSceneDuration());
        out.put("timeRemapRangeMin", settings.timeRemapRangeMin());
        out.put("timeRemapRangeMax", settings.timeRemapRangeMax());
        final Map<String, Object> size = new LinkedHashMap<>();
        size.put("width", settings.resourceSceneSize().width());
        size.put("height", settings.resourceSceneSize().height());
        out.put("resourceSceneSize", size);
        out.put("timeRemapAttributeId", settings.timeRemapAttributeId().orElse(null));
        return out;
    }

    private static Map<String, Object> projectMotionSyncState(final AnimationTrackMotionSyncState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put(
                "accessibleSettingId",
                state.accessibleSetting().map(s -> s.id()).orElse(null));
        out.put("accessibleSettingTemporary", state.accessibleSettingTemporary());
        out.put("hasTemporarySettings", state.hasTemporarySettings());
        out.put(
                "referredSettingIds",
                state.referredSettings().stream().map(s -> s.id()).toList());
        out.put(
                "temporarySettingIds",
                state.temporarySettings().stream().map(s -> s.id()).toList());
        return out;
    }

    private static Map<String, Object> projectTrack(
            final AnimationTrack track,
            final boolean includeKeyframes,
            final boolean includeFormAnimation,
            final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("guid", track.guid());
        out.put("name", track.name());
        out.put("kind", track.kind().name());
        out.put("startFrame", track.startFrame());
        out.put("durationFrames", track.durationFrames());
        out.put("keyframeFrames", track.keyframeFrames());
        out.put("visible", track.visible());
        out.put("editable", track.editable());
        out.put("muted", track.muted());
        out.put("repeat", track.repeat());
        out.put("guide", track.guide());
        out.put("soloSwitch", track.soloSwitch());
        out.put("soloOrVisible", track.soloOrVisible());
        out.put("internalOffset", track.internalOffset());
        final Point2 originPoint = track.originPoint();
        if (originPoint != null) {
            final Map<String, Object> originMap = new LinkedHashMap<>();
            originMap.put("x", originPoint.x());
            originMap.put("y", originPoint.y());
            out.put("originPoint", originMap);
        } else {
            out.put("originPoint", null);
        }
        out.put("linkedModelGuid", track.linkedModelGuid().orElse(null));
        out.put("linkedSceneGuid", track.linkedSceneGuid().orElse(null));
        out.put("textContent", track.textContent().orElse(null));
        out.put(
                "textStyle",
                track.textStyle().map(McpAnimationDomain::projectTextStyle).orElse(null));
        final Map<String, String> userDataEvents = new LinkedHashMap<>();
        track.userDataEvents().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> userDataEvents.put(String.valueOf(entry.getKey()), entry.getValue()));
        out.put("userDataEvents", userDataEvents);
        out.put(
                "eyeBlinkEffect",
                track.eyeBlinkEffect().map(McpAnimationDomain::projectEyeBlink).orElse(null));
        out.put(
                "lipSyncEffect",
                track.lipSyncEffect().map(McpAnimationDomain::projectLipSync).orElse(null));
        out.put(
                "formEditEffect",
                track.formEditEffect().map(McpAnimationDomain::projectFormEdit).orElse(null));
        out.put(
                "paramCtrlGroupsEffect",
                track.paramCtrlGroupsEffect()
                        .map(effect -> projectParamCtrlGroupsEffect(effect, includeKeyframes, includeCapabilities))
                        .orElse(null));
        out.put(
                "sceneTrackSettings",
                track.sceneTrackSettings()
                        .map(McpAnimationDomain::projectSceneTrackSettings)
                        .orElse(null));
        Map<String, Object> motionSyncState;
        try {
            motionSyncState = track.motionSyncState()
                    .map(McpAnimationDomain::projectMotionSyncState)
                    .orElse(null);
        } catch (final UnsupportedOperationException unavailable) {
            motionSyncState = null;
        }
        out.put("motionSyncState", motionSyncState);
        if (includeFormAnimation) {
            out.put(
                    "formAnimation",
                    track.formAnimation()
                            .map(formAnim ->
                                    formAnim
                                            .readObjectSnapshots(Optional.empty(), Optional.empty(), Optional.empty())
                                            .stream()
                                            .map(snapshot -> projectFormObjectTrack(snapshot, false, false))
                                            .toList())
                            .orElse(null));
        }
        out.put(
                "attributes",
                track.attributes().stream()
                        .map(attr -> projectAttribute(attr, includeKeyframes, includeCapabilities))
                        .toList());
        out.put(
                "children",
                track.children().stream()
                        .map(child -> projectTrack(child, includeKeyframes, includeFormAnimation, includeCapabilities))
                        .toList());
        return out;
    }

    private static Map<String, Object> projectParamCtrlGroupsEffect(
            final AnimationParamCtrlGroupsEffect effect,
            final boolean includeKeyframes,
            final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", effect.active());
        out.put("name", effect.name());
        out.put(
                "groups",
                effect.groups().stream()
                        .map(group -> projectParamCtrlGroup(group, includeKeyframes, includeCapabilities))
                        .toList());
        out.put(
                "markerAttributes",
                effect.markerAttributes().stream()
                        .map(attr -> projectAttribute(attr, includeKeyframes, includeCapabilities))
                        .toList());
        return out;
    }

    private static Map<String, Object> projectParamCtrlGroup(
            final AnimationParamCtrlGroupsEffect.Group group,
            final boolean includeKeyframes,
            final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("headControllerGuid", group.headControllerGuid());
        out.put("expanded", group.expanded());
        out.put("controllerGuids", group.controllerGuids());
        out.put(
                "blendAttribute",
                group.blendAttribute()
                        .map(attr -> projectAttribute(attr, includeKeyframes, includeCapabilities))
                        .orElse(null));
        return out;
    }

    private static Map<String, Object> projectAttribute(
            final AnimationAttribute attribute, final boolean includeKeyframes, final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("guid", attribute.guid());
        out.put("id", attribute.id());
        out.put("name", attribute.name());
        out.put("effectId", attribute.effectId());
        out.put("parameterId", attribute.parameterId().map(id -> id.value()).orElse(null));
        out.put("partId", attribute.partId().map(id -> id.value()).orElse(null));
        out.put("kind", attribute.kind().name());
        out.put("active", attribute.active());
        out.put("editable", attribute.editable());
        out.put(
                "fadeInMillis",
                attribute.fadeInMillis().isPresent() ? attribute.fadeInMillis().getAsInt() : null);
        out.put(
                "fadeOutMillis",
                attribute.fadeOutMillis().isPresent()
                        ? attribute.fadeOutMillis().getAsInt()
                        : null);
        if (includeCapabilities) {
            out.put("intervalCapabilities", projectIntervalCapabilities(attribute.intervalCapabilities()));
        }
        if (includeKeyframes) {
            out.put(
                    "keyframes",
                    attribute.keyframes().stream()
                            .map(McpAnimationDomain::projectKeyframe)
                            .toList());
        }
        return out;
    }

    private static Map<String, Object> projectIntervalCapabilities(final AnimationIntervalCapabilities capabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("supportsInterpolation", capabilities.supportsInterpolation());
        out.put("supportsEasingPreset", capabilities.supportsEasingPreset());
        out.put("supportsFrameStep", capabilities.supportsFrameStep());
        out.put("supportsHandleTools", capabilities.supportsHandleTools());
        out.put("readOnlyReason", capabilities.readOnlyReason().orElse(null));
        return out;
    }

    private static Map<String, Object> projectKeyframe(final AnimationKeyframe keyframe) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("frame", keyframe.frame());
        out.put("value", keyframe.value().isPresent() ? keyframe.value().getAsDouble() : null);
        out.put(
                "pointValue",
                keyframe.pointValue()
                        .map(point -> Map.<String, Object>of("x", point.x(), "y", point.y()))
                        .orElse(null));
        out.put("curveType", keyframe.curveType().map(Enum::name).orElse(null));
        out.put(
                "inHandle",
                keyframe.inHandle().map(McpAnimationDomain::projectHandle).orElse(null));
        out.put(
                "outHandle",
                keyframe.outHandle().map(McpAnimationDomain::projectHandle).orElse(null));
        out.put("forceFixSmoothHandle", keyframe.forceFixSmoothHandle().orElse(null));
        return out;
    }

    private static Map<String, Object> projectHandle(final AnimationBezierHandle handle) {
        return Map.of("frame", handle.frame(), "value", handle.value(), "corner", handle.corner());
    }

    private static AnimationCurveType parseCurveType(final Object raw) {
        final String name = requireText(raw, "curveType");
        try {
            return AnimationCurveType.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid curveType: " + name, failure);
        }
    }

    private static AnimationTrackKind parseTrackKind(final Object raw) {
        final String name = requireText(raw, "trackKind");
        try {
            return AnimationTrackKind.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid trackKind: " + name, failure);
        }
    }

    private static String requireString(final Object raw, final String name) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return text;
    }

    private static AnimationBezierHandle optionalHandle(final Object raw) {
        if (raw == null) {
            return null;
        }
        return requireHandle(raw, "handle");
    }

    private static AnimationBezierHandle requireHandle(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        final float frame = (float) requireDouble(map.get("frame"), name + ".frame");
        final double value = requireDouble(map.get("value"), name + ".value");
        final boolean corner = requireBool(map.get("corner"), name + ".corner");
        return new AnimationBezierHandle(frame, value, corner);
    }

    private static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("Expected string value");
        }
        return text;
    }

    private static String requireText(final Object raw, final String name) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return text.strip();
    }

    private static int requireInt(final Object raw, final String name) {
        if (!(raw instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.floor(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        return number.intValue();
    }

    private static double requireDouble(final Object raw, final String name) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        return number.doubleValue();
    }

    private static boolean requireBool(final Object raw, final String name) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return value;
    }

    private Map<String, Object> effectsRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", track.guid());
            out.put(
                    "eyeBlinkEffect",
                    track.eyeBlinkEffect()
                            .map(McpAnimationDomain::projectEyeBlink)
                            .orElse(null));
            out.put(
                    "lipSyncEffect",
                    track.lipSyncEffect()
                            .map(McpAnimationDomain::projectLipSync)
                            .orElse(null));
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> effectsWrite(final Map<String, Object> args) {
        return idempotentWrite(EFFECTS_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            final boolean active = requireBool(args.get("active"), "active");
            final String name = requireString(args.get("name"), "name");
            final List<ParameterId> targetParameterIds = parseParameterIds(args.get("targetParameterIds"));
            final boolean invert = requireBool(args.get("invert"), "invert");
            final boolean relative = requireBool(args.get("relative"), "relative");
            switch (action) {
                case "setEyeBlink" ->
                    track.setEyeBlinkEffect(
                            new AnimationEyeBlinkEffect(active, name, targetParameterIds, invert, relative));
                case "setLipSync" -> {
                    final String syncGuid = optionalText(args.get("syncTrackGuid"));
                    track.setLipSyncEffect(new AnimationLipSyncEffect(
                            active, name, targetParameterIds, Optional.ofNullable(syncGuid), invert, relative));
                }
                default -> throw new IllegalArgumentException("Unsupported effects action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, 1, null);
        });
    }

    private Map<String, Object> templateRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final String trackGuid = requireText(args.get("trackGuid"), "trackGuid");
            final int startFrame = requireInt(args.get("startFrame"), "startFrame");
            final int endFrame = requireInt(args.get("endFrame"), "endFrame");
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
                            .map(McpAnimationDomain::projectTemplateRow)
                            .toList());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> templateApply(final Map<String, Object> args) {
        return idempotentWrite(TEMPLATE_APPLY, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final String targetTrackGuid = requireText(args.get("targetTrackGuid"), "targetTrackGuid");
            final int targetStartFrame = requireInt(args.get("targetStartFrame"), "targetStartFrame");
            final boolean replaceExisting = Boolean.TRUE.equals(args.get("replaceExisting"));
            final AnimationTemplate template = parseTemplate(args.get("template"));
            final AnimationTemplateApplyResult result =
                    scene.applyTemplate(template, targetTrackGuid, targetStartFrame, replaceExisting);
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operationId", requireText(args.get("operationId"), "operationId"));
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
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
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
                            .map(McpAnimationDomain::projectBookmarkTrack)
                            .toList());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> bookmarkWrite(final Map<String, Object> args) {
        return idempotentWrite(BOOKMARK_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final String action = requireText(args.get("action"), "action");
            final String operationId = requireText(args.get("operationId"), "operationId");
            final AnimationParameterBookmarkService bookmarks = cubism.animationParameterBookmarks();
            final String sceneName = scene.name();
            switch (action) {
                case "createLabel" ->
                    bookmarks.createLabel(new AnimationParameterBookmarkService.ParameterBookmarkCreateRequest(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireString(args.get("title"), "title"),
                            parseParameterIds(args.get("paramIds")),
                            parseBookmarkPosition(args)));
                case "renameLabel" ->
                    bookmarks.renameLabel(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            requireString(args.get("title"), "title"));
                case "updateParameters" ->
                    bookmarks.updateLabelParameters(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            parseParameterIds(args.get("paramIds")));
                case "updatePosition" ->
                    bookmarks.updateLabelPosition(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            parseBookmarkPosition(args));
                case "deleteLabel" ->
                    bookmarks.deleteLabel(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"));
                case "moveLabel" ->
                    bookmarks.moveLabel(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            requireInt(args.get("toIndex"), "toIndex"));
                case "moveCarrierTrack" ->
                    bookmarks.moveCarrierTrack(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("toIndex"), "toIndex"));
                case "copyLabels" -> {
                    final AnimationParameterBookmarkService.ParameterBookmarkCopyResult copied =
                            bookmarks.copyLabels(new AnimationParameterBookmarkService.ParameterBookmarkCopyRequest(
                                    sceneName,
                                    requireText(args.get("sourceTrackGuid"), "sourceTrackGuid"),
                                    requireTextList(args.get("targetTrackGuids"), "targetTrackGuids"),
                                    parseIntegerList(args.get("labelIndices")),
                                    parseConflictPolicy(args.get("conflictPolicy"))));
                    final Map<String, Object> copyOut = new LinkedHashMap<>();
                    copyOut.put("ok", true);
                    copyOut.put("operationId", operationId);
                    copyOut.put("action", action);
                    copyOut.put("affectedCount", copied.copiedCount());
                    copyOut.put("skippedCount", copied.skippedCount());
                    copyOut.put(
                            "targets",
                            copied.targets().stream()
                                    .map(McpAnimationDomain::projectBookmarkCopyTarget)
                                    .toList());
                    return McpWriteResults.envelope(copyOut);
                }
                default -> throw new IllegalArgumentException("Unsupported bookmark action: " + action);
            }
            return writeResult(operationId, action, 1, null);
        });
    }

    private static Map<String, Object> projectBookmarkTrack(
            final AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot track) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("trackGuid", track.trackGuid());
        out.put("trackName", track.trackName());
        out.put(
                "labels",
                track.labels().stream()
                        .map(McpAnimationDomain::projectBookmarkLabel)
                        .toList());
        return out;
    }

    private static Map<String, Object> projectBookmarkLabel(
            final AnimationParameterBookmarkService.ParameterBookmarkSnapshot label) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("index", label.index());
        out.put("title", label.title());
        out.put("paramIds", label.paramIds().stream().map(ParameterId::value).toList());
        out.put("trackPosition", projectPoint(label.position().trackPosition()));
        out.put("canvasPosition", projectPoint(label.position().canvasPosition()));
        out.put("viewPosition", projectPoint(label.position().viewPosition()));
        out.put("windowX", label.position().windowX());
        out.put("windowY", label.position().windowY());
        return out;
    }

    private static Map<String, Object> projectBookmarkCopyTarget(
            final AnimationParameterBookmarkService.ParameterBookmarkCopyTarget target) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("trackGuid", target.trackGuid());
        out.put("copiedTitles", target.copiedTitles());
        out.put("skippedReasons", target.skippedReasons());
        out.put(
                "missingParameters",
                target.missingParameters().stream().map(ParameterId::value).toList());
        return out;
    }

    private static Map<String, Object> projectPoint(final Point2 point) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("x", point.x());
        out.put("y", point.y());
        return out;
    }

    private static AnimationParameterBookmarkService.ParameterBookmarkPosition parseBookmarkPosition(
            final Map<String, Object> args) {
        return new AnimationParameterBookmarkService.ParameterBookmarkPosition(
                parsePoint(args.get("trackPosition")),
                parsePoint(args.get("canvasPosition")),
                parsePoint(args.get("viewPosition")),
                optionalIntOrZero(args.get("windowX")),
                optionalIntOrZero(args.get("windowY")));
    }

    private static Point2 parsePoint(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Label coordinates must be objects with x and y");
        }
        return new Point2((float) requireDouble(map.get("x"), "x"), (float) requireDouble(map.get("y"), "y"));
    }

    private static int optionalIntOrZero(final Object raw) {
        return raw == null ? 0 : requireInt(raw, "windowPosition");
    }

    private static List<String> requireTextList(final Object raw, final String name) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException(name + " must be a non-empty array");
        }
        final List<String> values = new ArrayList<>(list.size());
        for (final Object item : list) {
            values.add(requireText(item, name + "[]"));
        }
        return List.copyOf(values);
    }

    private static List<Integer> parseIntegerList(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("labelIndices must be an array");
        }
        final List<Integer> values = new ArrayList<>(list.size());
        for (final Object item : list) {
            values.add(requireInt(item, "labelIndices[]"));
        }
        return List.copyOf(values);
    }

    private static AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy parseConflictPolicy(
            final Object raw) {
        if (raw == null) {
            return AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy.SKIP_DUPLICATE_PARAMETERS;
        }
        final String name = requireText(raw, "conflictPolicy");
        for (final AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy policy :
                AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy.values()) {
            if (policy.name().equals(name)) {
                return policy;
            }
        }
        throw new IllegalArgumentException("Unsupported conflictPolicy: " + name);
    }

    private static Map<String, Object> projectEyeBlink(final AnimationEyeBlinkEffect effect) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", effect.active());
        out.put("name", effect.name());
        out.put(
                "targetParameterIds",
                effect.targetParameterIds().stream().map(ParameterId::value).toList());
        out.put("invert", effect.invert());
        out.put("relative", effect.relative());
        return out;
    }

    private static Map<String, Object> projectLipSync(final AnimationLipSyncEffect effect) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", effect.active());
        out.put("name", effect.name());
        out.put(
                "targetParameterIds",
                effect.targetParameterIds().stream().map(ParameterId::value).toList());
        out.put("syncTrackGuid", effect.syncTrackGuid().orElse(null));
        out.put("invert", effect.invert());
        out.put("relative", effect.relative());
        return out;
    }

    private static Map<String, Object> projectFormEdit(final AnimationFormEditEffect effect) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("applyEditResult", effect.applyEditResult());
        out.put("localFormAnimation", effect.localFormAnimation());
        out.put("flattenView", effect.flattenView());
        return out;
    }

    private static Map<String, Object> projectTemplateRow(final AnimationTemplateRow row) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("attributeId", row.attributeId());
        out.put(
                "keyframes",
                row.keyframes().stream()
                        .map(McpAnimationDomain::projectKeyframe)
                        .toList());
        out.put("rangeMin", row.rangeMin().isPresent() ? row.rangeMin().getAsDouble() : null);
        out.put("rangeMax", row.rangeMax().isPresent() ? row.rangeMax().getAsDouble() : null);
        out.put("orderNumber", row.orderNumber().isPresent() ? row.orderNumber().getAsInt() : null);
        return out;
    }

    private static AnimationTemplate parseTemplate(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("template must be an object");
        }
        final int startFrame = requireInt(map.get("startFrame"), "template.startFrame");
        final int endFrame = requireInt(map.get("endFrame"), "template.endFrame");
        final Object rawRows = map.get("rows");
        if (!(rawRows instanceof List<?> list)) {
            throw new IllegalArgumentException("template.rows must be an array");
        }
        final List<AnimationTemplateRow> rows = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> rowMap)) {
                throw new IllegalArgumentException("template.rows entries must be objects");
            }
            final String attrId = requireText(rowMap.get("attributeId"), "row.attributeId");
            final Object rawKfs = rowMap.get("keyframes");
            if (!(rawKfs instanceof List<?> kfList)) {
                throw new IllegalArgumentException("row.keyframes must be an array");
            }
            final List<AnimationKeyframe> keyframes = new ArrayList<>(kfList.size());
            for (final Object kfObj : kfList) {
                if (!(kfObj instanceof Map<?, ?> kfMap)) {
                    throw new IllegalArgumentException("row.keyframes entries must be objects");
                }
                final int frame = requireInt(kfMap.get("frame"), "keyframe.frame");
                final Object ptObj = kfMap.get("pointValue");
                if (ptObj instanceof Map<?, ?> ptMap) {
                    final float px = (float) requireDouble(ptMap.get("x"), "pointValue.x");
                    final float py = (float) requireDouble(ptMap.get("y"), "pointValue.y");
                    keyframes.add(AnimationKeyframe.point(frame, px, py));
                } else {
                    final double val = requireDouble(kfMap.get("value"), "keyframe.value");
                    final Object rawCt = kfMap.get("curveType");
                    if (rawCt == null) {
                        keyframes.add(AnimationKeyframe.scalar(frame, val));
                    } else {
                        final AnimationCurveType ct = parseCurveType(rawCt);
                        final AnimationBezierHandle inH = optionalHandle(kfMap.get("inHandle"));
                        final AnimationBezierHandle outH = optionalHandle(kfMap.get("outHandle"));
                        final Boolean forceFixSmoothHandle = kfMap.get("forceFixSmoothHandle") == null
                                ? null
                                : requireBool(kfMap.get("forceFixSmoothHandle"), "keyframe.forceFixSmoothHandle");
                        keyframes.add(AnimationKeyframe.scalar(
                                frame,
                                val,
                                ct,
                                Optional.ofNullable(inH),
                                Optional.ofNullable(outH),
                                Optional.ofNullable(forceFixSmoothHandle)));
                    }
                }
            }
            final OptionalDouble rangeMin = rowMap.get("rangeMin") == null
                    ? OptionalDouble.empty()
                    : OptionalDouble.of(requireDouble(rowMap.get("rangeMin"), "row.rangeMin"));
            final OptionalDouble rangeMax = rowMap.get("rangeMax") == null
                    ? OptionalDouble.empty()
                    : OptionalDouble.of(requireDouble(rowMap.get("rangeMax"), "row.rangeMax"));
            final OptionalInt orderNumber = optionalNullableInt(rowMap.get("orderNumber"), "row.orderNumber");
            rows.add(new AnimationTemplateRow(attrId, keyframes, rangeMin, rangeMax, orderNumber));
        }
        return new AnimationTemplate(startFrame, endFrame, rows);
    }

    private static Map<String, Object> projectTextStyle(final AnimationTextStyle style) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("fontName", style.fontName());
        out.put("fontStyle", style.fontStyle());
        out.put("fontSize", style.fontSize());
        out.put("fillColor", projectRgbaColor(style.fillColor()));
        out.put("strokeColor", projectRgbaColor(style.strokeColor()));
        out.put("strokeWidth", style.strokeWidth());
        out.put("lineFeed", style.lineFeed());
        out.put("verticalLine", style.verticalLine());
        out.put("textAlign", style.textAlign().name());
        out.put("cap", style.cap());
        out.put("join", style.join());
        out.put("miterLimit", style.miterLimit());
        return out;
    }

    private static Map<String, Object> projectRgbaColor(final Color color) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("red", color.red());
        out.put("green", color.green());
        out.put("blue", color.blue());
        out.put("alpha", color.alpha());
        return out;
    }

    private static AnimationTextStyle parseTextStyle(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("textStyle must be an object");
        }
        final String fontName = requireText(map.get("fontName"), "textStyle.fontName");
        final int fontStyle = requireInt(map.get("fontStyle"), "textStyle.fontStyle");
        final float fontSize = (float) requireDouble(map.get("fontSize"), "textStyle.fontSize");
        final Color fillColor = parseRgbaColor(map.get("fillColor"), "textStyle.fillColor");
        final Color strokeColor = parseRgbaColor(map.get("strokeColor"), "textStyle.strokeColor");
        final float strokeWidth = (float) requireDouble(map.get("strokeWidth"), "textStyle.strokeWidth");
        final float lineFeed = (float) requireDouble(map.get("lineFeed"), "textStyle.lineFeed");
        final boolean verticalLine = requireBool(map.get("verticalLine"), "textStyle.verticalLine");
        final AnimationTextStyle.TextAlignment textAlign = parseTextAlignment(map.get("textAlign"));
        final int cap = requireInt(map.get("cap"), "textStyle.cap");
        final int join = requireInt(map.get("join"), "textStyle.join");
        final float miterLimit = (float) requireDouble(map.get("miterLimit"), "textStyle.miterLimit");
        return new AnimationTextStyle(
                fontName,
                fontStyle,
                fontSize,
                fillColor,
                strokeColor,
                strokeWidth,
                lineFeed,
                verticalLine,
                textAlign,
                cap,
                join,
                miterLimit);
    }

    private static Color parseRgbaColor(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object with red, green, blue, and alpha");
        }
        final float red = (float) requireDouble(map.get("red"), name + ".red");
        final float green = (float) requireDouble(map.get("green"), name + ".green");
        final float blue = (float) requireDouble(map.get("blue"), name + ".blue");
        final float alpha = (float) requireDouble(map.get("alpha"), name + ".alpha");
        return new Color(red, green, blue, alpha);
    }

    private static AnimationTextStyle.TextAlignment parseTextAlignment(final Object raw) {
        final String name = requireText(raw, "textStyle.textAlign");
        try {
            return AnimationTextStyle.TextAlignment.valueOf(name);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid textStyle.textAlign: " + name, failure);
        }
    }

    private static Point2 parseOriginPoint(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("originPoint must be an object with numeric x and y");
        }
        final float x = (float) requireDouble(map.get("x"), "originPoint.x");
        final float y = (float) requireDouble(map.get("y"), "originPoint.y");
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("originPoint coordinates must be finite floats");
        }
        return new Point2(x, y);
    }

    private static List<ParameterId> parseParameterIds(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("targetParameterIds must be an array");
        }
        final List<ParameterId> ids = new ArrayList<>(list.size());
        for (final Object item : list) {
            ids.add(new ParameterId(requireText(item, "targetParameterIds[]")));
        }
        return List.copyOf(ids);
    }

    private static OptionalInt optionalNullableInt(final Object raw, final String name) {
        if (raw == null) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(requireInt(raw, name));
    }

    private static Map<String, Object> writeResult(
            final String operationId, final String action, final Integer affectedCount, final String createdGuid) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", operationId);
        out.put("action", action);
        if (affectedCount != null) {
            out.put("affectedCount", affectedCount);
        }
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

    private record ResultKey(String session, String id) {}

    private record StoredResult(String fingerprint, Map<String, Object> output) {}

    private record ResolvedPhysicsBakeTarget(
            CubismModel activeModel, String animationName, String sceneGuid, String sceneName, String trackGuid) {}

    private static final class NoActiveDocumentException extends RuntimeException {}

    private static final class NoAnimationDocumentException extends RuntimeException {}
}
