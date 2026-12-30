package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.*;
import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataSummaryFormatters.*;

import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldSpec;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code SimpleUndo} entries backed by any of the 17 concrete Cubism {@code *_forUndo}
 * and {@code *_forundo} payload classes through a declarative field-descriptor registry.
 */
final class BasicDataUndoDecoder {

    private static final List<PayloadHandler> HANDLERS = List.of(
            new PayloadHandler(
                    TOPOLOGY_CLASS,
                    EditorHistorySemanticSelectorContract.ART_MESH_TOPOLOGY_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTopology),
            basicControllableHandler(
                    BASIC_ART_MESH_CLASS,
                    ModelTargetProjection.TYPE_ART_MESH,
                    ART_MESH_BASIC_DATA_ALIASES,
                    ART_MESH_FIELDS),
            basicControllableHandler(
                    BASIC_ART_PATH_CLASS,
                    ModelTargetProjection.TYPE_ART_PATH,
                    ART_PATH_BASIC_DATA_ALIASES,
                    ART_PATH_FIELDS),
            basicControllableHandler(
                    BASIC_WARP_CLASS, ModelTargetProjection.TYPE_WARP_DEFORMER, WARP_BASIC_DATA_ALIASES, WARP_FIELDS),
            basicControllableHandler(
                    BASIC_ROTATION_CLASS,
                    ModelTargetProjection.TYPE_ROTATION_DEFORMER,
                    ROTATION_BASIC_DATA_ALIASES,
                    ROTATION_FIELDS),
            basicControllableHandler(
                    BASIC_PART_CLASS, ModelTargetProjection.TYPE_PART, PART_BASIC_DATA_ALIASES, PART_FIELDS),
            basicControllableHandler(
                    BASIC_GLUE_CLASS, ModelTargetProjection.TYPE_GLUE, GLUE_BASIC_DATA_ALIASES, GLUE_FIELDS),
            basicControllableHandler(
                    BASIC_ALIAS_CLASS, ModelTargetProjection.TYPE_ALIAS, ALIAS_HANDLER_REQUIRED_ALIASES, ALIAS_FIELDS),
            basicControllableHandler(BASIC_DRAWABLE_CLASS, null, DRAWABLE_BASIC_DATA_ALIASES, DRAWABLE_FIELDS),
            basicControllableHandler(BASIC_DEFORMER_CLASS, null, DEFORMER_BASIC_DATA_ALIASES, DEFORMER_FIELDS),
            basicControllableHandler(BASIC_AFFECTER_CLASS, null, AFFECTER_BASIC_DATA_ALIASES, AFFECTER_FIELDS),
            basicControllableHandler(BASIC_CLASS, null, CORE_BASIC_DATA_ALIASES, BASE_CONTROLLABLE_FIELDS),
            new PayloadHandler(
                    BRUSH_UNDO_CLASS, BRUSH_HANDLER_REQUIRED_ALIASES, BasicDataUndoDecoder::decodeArtPathBrush),
            new PayloadHandler(
                    SCENE_BASIC_CLASS,
                    SCENE_BASIC_HANDLER_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeSceneBasicData),
            new PayloadHandler(
                    SCENE_SEL_CLASS,
                    EditorHistorySemanticSelectorContract.SCENE_SELECTION_INFO_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeSceneSelectionInfo),
            new PayloadHandler(
                    TRACK_BASIC_CLASS,
                    TRACK_BASIC_HANDLER_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTrackBasicData),
            new PayloadHandler(
                    TRACK_FORM_ANIM_CLASS,
                    EditorHistorySemanticSelectorContract.TRACK_FORM_ANIMATION_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTrackFormAnimation));

    private static final Map<String, PayloadFieldCoverage> FIELD_COVERAGE_MANIFEST = buildFieldCoverageManifest();

    private static Map<String, PayloadFieldCoverage> buildFieldCoverageManifest() {
        final Map<String, PayloadFieldCoverage> manifest = new LinkedHashMap<>();
        for (final Map.Entry<String, BasicDataFieldCatalog.FieldCoverageEntry> entry :
                BasicDataFieldCatalog.buildFieldCoverageManifest().entrySet()) {
            manifest.put(
                    entry.getKey(),
                    new PayloadFieldCoverage(
                            entry.getValue().boundHostFields(), entry.getValue().ignoredHostFields()));
        }
        return Collections.unmodifiableMap(manifest);
    }

    private BasicDataUndoDecoder() {}

    /** Decodes a {@code SimpleUndo} payload if it matches any of the 17 registered payload classes. */
    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (undo == null || target == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        for (final PayloadHandler handler : HANDLERS) {
            if (NativeHistoryDecoderRegistry.authorized(resolver, handler.requiredAliases())
                    && handles.isExactClass(handler.classAlias(), undo)
                    && handles.isExactClass(handler.classAlias(), target)) {
                return Optional.of(handler.decoder().decode(entry, label, target, undo, redo, context));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the declarative field coverage manifest across all 17 registered {@code *_forUndo}
     * / {@code *_forundo} payload classes, keyed by payload class selector alias.
     */
    static Map<String, PayloadFieldCoverage> fieldCoverageManifest() {
        return FIELD_COVERAGE_MANIFEST;
    }

    private static PayloadHandler basicControllableHandler(
            final String classAlias,
            final String explicitTargetType,
            final Set<String> requiredAliases,
            final List<BasicDataFieldSpec> descriptors) {
        return new PayloadHandler(
                classAlias,
                requiredAliases,
                (entry, label, target, undo, redo, context) -> decodeControllableBasicData(
                        entry, label, target, undo, redo, classAlias, explicitTargetType, descriptors, context));
    }

    private static NativeHistoryDecodeResult decodeControllableBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final String classAlias,
            final String explicitTargetType,
            final List<BasicDataFieldSpec> descriptors,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), BASIC_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final Optional<HistoryTarget> resolvedTarget = explicitTargetType != null
                ? Optional.of(ModelTargetProjection.resolveTyped(resolver, source, explicitTargetType))
                : ModelTargetProjection.resolve(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry, label, undo, redo, classAlias, source, resolvedTarget.orElseThrow(), descriptors, context);
    }

    private static NativeHistoryDecodeResult decodeArtPathBrush(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), BRUSH_UNDO_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveArtPathBrush(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry,
                label,
                undo,
                redo,
                BRUSH_UNDO_CLASS,
                source,
                resolvedTarget.orElseThrow(),
                ART_PATH_BRUSH_FIELDS,
                context);
    }

    private static NativeHistoryDecodeResult decodeSceneBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), SCENE_BASIC_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveScene(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry,
                label,
                undo,
                redo,
                SCENE_BASIC_CLASS,
                source,
                resolvedTarget.orElseThrow(),
                SCENE_BASIC_FIELDS,
                context);
    }

    private static NativeHistoryDecodeResult decodeSceneSelectionInfo(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final Object source = readMember(resolver, handles, SCENE_SEL_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveScene(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(handles, entry, SCENE_SEL_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder =
                useLivePost ? handles.basicData().sceneSourceTimelineInfo().invoke(source) : postState.holder();
        if (postHolder == null) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        diffDescriptors(resolver, handles, undo, postHolder, useLivePost, SCENE_SELECTION_FIELDS, changes);
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeTrackBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), TRACK_BASIC_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveTrack(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry,
                label,
                undo,
                redo,
                TRACK_BASIC_CLASS,
                source,
                resolvedTarget.orElseThrow(),
                TRACK_BASIC_FIELDS,
                context);
    }

    private static NativeHistoryDecodeResult decodeDescriptorPayload(
            final Object entry,
            final String label,
            final Object undo,
            final Object redo,
            final String classAlias,
            final Object source,
            final HistoryTarget historyTarget,
            final List<BasicDataFieldSpec> descriptors,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final PostState postState = resolvePostState(handles, entry, classAlias, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        diffDescriptors(resolver, handles, undo, postState.holder(), postState.useLivePost(), descriptors, changes);
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static void diffDescriptors(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<BasicDataFieldSpec> descriptors,
            final List<HistoryChange> changes) {
        for (final BasicDataFieldSpec descriptor : descriptors) {
            if (!isDescriptorAuthorized(resolver, useLivePost, descriptor)) {
                continue;
            }
            final Object beforeRaw = readMember(resolver, handles, descriptor.undoAlias(), undo);
            final Object afterRaw;
            if (useLivePost) {
                if (descriptor.liveInstanceGuardAlias() != null
                        && !handles.catalogClass(descriptor.liveInstanceGuardAlias())
                                .isInstance(postHolder)) {
                    afterRaw = null;
                } else {
                    afterRaw = handles.catalogMethod(descriptor.liveAlias()).invoke(postHolder);
                }
            } else {
                afterRaw = readMember(resolver, handles, descriptor.undoAlias(), postHolder);
            }
            BasicDataValueCodec.valueOf(descriptor.codecName())
                    .compare(handles, changes, descriptor.property(), beforeRaw, afterRaw);
        }
    }

    private static boolean isDescriptorAuthorized(
            final VerifiedMemberResolver resolver, final boolean useLivePost, final BasicDataFieldSpec descriptor) {
        if (!hasPair(resolver, useLivePost, descriptor.liveAlias(), descriptor.undoAlias())) {
            return false;
        }
        if (useLivePost
                && descriptor.liveInstanceGuardAlias() != null
                && !resolver.hasAlias(descriptor.liveInstanceGuardAlias())) {
            return false;
        }
        for (final String extra : descriptor.extraAliases()) {
            if (!resolver.hasAlias(extra)) {
                return false;
            }
        }
        return true;
    }

    private static NativeHistoryDecodeResult decodeTrackFormAnimation(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final Object source = readMember(resolver, handles, TRACK_FORM_ANIM_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveTrack(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(handles, entry, TRACK_FORM_ANIM_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final Object beforeSet = readMember(resolver, handles, TRACK_FORM_ANIM_SET, undo);
        final Object afterSet;
        if (postState.useLivePost()) {
            afterSet = handles.core().liveTrackModelClass().isInstance(source)
                    ? handles.basicData().trackModelFormAnimationSet().invoke(source)
                    : null;
        } else {
            afterSet = readMember(resolver, handles, TRACK_FORM_ANIM_SET, postState.holder());
        }
        final List<HistoryChange> changes = new ArrayList<>();
        final String beforeSummary = formAnimationSummary(resolver, handles, beforeSet);
        final String afterSummary = formAnimationSummary(resolver, handles, afterSet);
        addChangeIfDifferent(changes, "formAnimation", beforeSummary, afterSummary);
        if (hasPair(resolver, postState.useLivePost(), LIVE_TRACK_FORM_EDIT, TRACK_FORM_ANIM_EDIT_EFFECT)
                && resolver.hasAlias(FORM_EDIT_APPLY)
                && resolver.hasAlias(FORM_EDIT_LOCAL)
                && resolver.hasAlias(FORM_EDIT_FLATTEN)) {
            final Object beforeEffect = readMember(resolver, handles, TRACK_FORM_ANIM_EDIT_EFFECT, undo);
            final Object afterEffect;
            if (postState.useLivePost()) {
                if (!handles.core().hasLiveTrackModelClass()) {
                    throw HistoryDecoderRuntime.missing(LIVE_TRACK_MODEL_CLASS);
                }
                if (handles.core().liveTrackModelClass().isInstance(source)) {
                    if (!handles.core().hasLiveTrackFormEdit()) {
                        throw HistoryDecoderRuntime.missing(LIVE_TRACK_FORM_EDIT);
                    }
                    afterEffect = handles.core().liveTrackFormEdit().invoke(source);
                } else {
                    afterEffect = null;
                }
            } else {
                afterEffect = readMember(resolver, handles, TRACK_FORM_ANIM_EDIT_EFFECT, postState.holder());
            }
            addChangeIfDifferent(
                    changes,
                    "formEditEffect",
                    formatFormEditEffect(handles, beforeEffect),
                    formatFormEditEffect(handles, afterEffect));
        }
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeTopology(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final Object source = readMember(resolver, handles, TOPOLOGY_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget =
                ModelTargetProjection.resolveTyped(resolver, source, ModelTargetProjection.TYPE_ART_MESH);
        final PostState postState = resolvePostState(handles, entry, TOPOLOGY_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final Object beforePos = readMember(resolver, handles, TOPOLOGY_POSITIONS, undo);
        final Object beforeIdx = readMember(resolver, handles, TOPOLOGY_INDICES, undo);
        final Object afterPos =
                readPost(resolver, handles, useLivePost, LIVE_MESH_POSITIONS, TOPOLOGY_POSITIONS, postHolder);
        final Object afterIdx =
                readPost(resolver, handles, useLivePost, LIVE_MESH_INDICES, TOPOLOGY_INDICES, postHolder);
        if (!(beforePos instanceof float[] bPos)
                || !(beforeIdx instanceof int[] bIdx)
                || !(afterPos instanceof float[] aPos)
                || !(afterIdx instanceof int[] aIdx)) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        if (!Arrays.equals(bPos, aPos) || !Arrays.equals(bIdx, aIdx)) {
            changes.add(new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    Optional.of("meshTopology"),
                    Optional.of(topologySummary(bPos.length, bIdx.length)),
                    Optional.of(topologySummary(aPos.length, aIdx.length)),
                    OBJECT_CONTEXT));
        }
        if (hasPair(resolver, useLivePost, LIVE_MESH_UVS, TOPOLOGY_UVS)) {
            final Object beforeUvs = readMember(resolver, handles, TOPOLOGY_UVS, undo);
            final Object afterUvs = readPost(resolver, handles, useLivePost, LIVE_MESH_UVS, TOPOLOGY_UVS, postHolder);
            if (beforeUvs instanceof float[] bUvs && afterUvs instanceof float[] aUvs) {
                if (!Arrays.equals(bUvs, aUvs)) {
                    addChangeIfDifferent(changes, "uvs", formatFloatArraySummary(bUvs), formatFloatArraySummary(aUvs));
                }
            } else if ((beforeUvs == null || beforeUvs instanceof float[])
                    && (afterUvs == null || afterUvs instanceof float[])) {
                addChangeIfDifferent(
                        changes, "uvs", formatFloatArraySummary(beforeUvs), formatFloatArraySummary(afterUvs));
            }
        }
        if (hasPair(resolver, useLivePost, LIVE_CULLING, TOPOLOGY_CULLING)) {
            final Object beforeCulling = readMember(resolver, handles, TOPOLOGY_CULLING, undo);
            final Object afterCulling =
                    readPost(resolver, handles, useLivePost, LIVE_CULLING, TOPOLOGY_CULLING, postHolder);
            compareBoolean(changes, "culling", beforeCulling, afterCulling);
        }
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static PostState resolvePostState(
            final HistoryDecoderRuntime handles,
            final Object entry,
            final String classAlias,
            final Object redo,
            final Object source,
            final NativeHistoryDecodeContext context) {
        if (redo != null) {
            if (!handles.isExactClass(classAlias, redo)) {
                return PostState.unsupportedValue();
            }
            return PostState.fromRedo(redo);
        }
        if (context.mayReadLiveTarget(entry)) {
            return PostState.fromLive(source);
        }
        return PostState.unavailable();
    }

    static NativeHistoryDecodeResult targetOnlyResult(
            final HistoryTarget historyTarget, final String label, final NativeHistoryDecodeContext context) {
        if (historyTarget.id().isEmpty() && historyTarget.displayName().isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_POST_UNAVAILABLE);
        }
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.of(),
                Optional.empty(),
                Optional.of(DIAGNOSTIC_POST_UNAVAILABLE)));
    }

    static NativeHistoryDecodeResult finalizeDetail(
            final HistoryTarget historyTarget,
            final String label,
            final List<HistoryChange> changes,
            final NativeHistoryDecodeContext context) {
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final boolean hasId = historyTarget.id().isPresent();
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                hasId ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.copyOf(changes),
                Optional.empty(),
                hasId ? Optional.empty() : Optional.of(DIAGNOSTIC_TARGET_UNRESOLVED)));
    }

    static void compareString(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        final String before = ModelTargetProjection.semanticString(beforeRaw);
        final String after = ModelTargetProjection.semanticString(afterRaw);
        if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                OBJECT_CONTEXT));
    }

    static void compareBoolean(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        if (!(beforeRaw instanceof Boolean left) || !(afterRaw instanceof Boolean right)) {
            return;
        }
        if (Objects.equals(left, right)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(Boolean.toString(left)),
                Optional.of(Boolean.toString(right)),
                OBJECT_CONTEXT));
    }

    private static String formAnimationSummary(
            final VerifiedMemberResolver resolver, final HistoryDecoderRuntime handles, final Object formAnimationSet) {
        if (formAnimationSet == null) {
            return HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "0", "0");
        }
        final FormScopeSummary global = summarizeFormScope(resolver, handles, formAnimationSet, Boolean.FALSE);
        final FormScopeSummary local = summarizeFormScope(resolver, handles, formAnimationSet, Boolean.TRUE);
        return HistoryVocabulary.encodeValueToken(
                "FORM_ANIMATION_ALL_FRAMES",
                Integer.toString(global.targets()),
                global.keyframes() + (global.truncated() ? "+" : ""),
                Integer.toString(local.targets()),
                local.keyframes() + (local.truncated() ? "+" : ""));
    }

    private static String formatIntStringMapSummary(final Object raw) {
        if (!(raw instanceof Map<?, ?> map) || map.isEmpty()) {
            return "";
        }
        final List<Integer> keys = new ArrayList<>();
        for (final Object key : map.keySet()) {
            if (key instanceof Integer intKey) {
                keys.add(intKey);
            }
        }
        Collections.sort(keys);
        final List<String> previewItems = new ArrayList<>(Math.min(keys.size(), NativeHistoryDecodeContext.MAX_NODES));
        int hash = 1;
        for (final Integer key : keys) {
            final String val = ModelTargetProjection.semanticString(map.get(key));
            hash = 31 * hash + Objects.hash(key, val);
            if (previewItems.size() < NativeHistoryDecodeContext.MAX_NODES) {
                previewItems.add(key + "=" + val);
            }
        }
        return encodeBoundedCollectionSummary(
                "ENTRY_COUNT", map.size(), "MAP_ENTRIES", previewItems, keys.size(), hash);
    }

    private static HistoryEnumValueEncoder.Domain enumDomainForProperty(final String property) {
        return switch (property) {
            case "colorComposition" -> HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION;
            case "alphaComposition" -> HistoryEnumValueEncoder.Domain.ALPHA_COMPOSITION;
            case "lineAlgorithm" -> HistoryEnumValueEncoder.Domain.LINE_ALGORITHM;
            case "lineAlignment" -> HistoryEnumValueEncoder.Domain.LINE_ALIGNMENT;
            case "drawingCurveType" -> HistoryEnumValueEncoder.Domain.DRAWING_CURVE_TYPE;
            case "defaultParameterCurveType", "defaultPartCurveType" -> HistoryEnumValueEncoder.Domain.CURVE_TYPE;
            case "targetVersion" -> HistoryEnumValueEncoder.Domain.ANIM_TARGET_VERSION;
            default -> null;
        };
    }

    private static FormScopeSummary summarizeFormScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object formAnimationSet,
            final Boolean isLocal) {
        final Object rawMap = handles.basicData().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> formMap)) {
            return new FormScopeSummary(0, 0, false);
        }
        int targets = 0;
        int keyframes = 0;
        boolean truncated = false;
        for (final Object value : formMap.values()) {
            if (targets >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            targets++;
            if (value instanceof Map<?, ?> nestedMap) {
                keyframes += nestedMap.size();
            } else if (value instanceof Collection<?> nestedCollection) {
                keyframes += nestedCollection.size();
            } else if (value != null && resolver.hasAlias(FORM_KEY_FORMS_KEYFRAMES)) {
                final Object rawList =
                        handles.basicData().formKeyFormsKeyframes().invoke(value);
                if (rawList instanceof Collection<?> keyformList) {
                    keyframes += keyformList.size();
                }
            }
        }
        return new FormScopeSummary(formMap.size(), keyframes, truncated);
    }

    private static boolean hasPair(
            final VerifiedMemberResolver resolver,
            final boolean useLivePost,
            final String liveAlias,
            final String undoAlias) {
        return resolver.hasAlias(undoAlias) && (!useLivePost || resolver.hasAlias(liveAlias));
    }

    private static String guidValue(final HistoryDecoderRuntime handles, final Object guid) {
        if (guid == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(handles.core().guidValue().invoke(guid));
    }

    private static String idValue(final HistoryDecoderRuntime handles, final String valueAlias, final Object idObj) {
        if (idObj == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(
                handles.catalogMethod(valueAlias).invoke(idObj));
    }

    private static String formatColor(final HistoryDecoderRuntime handles, final Object colorObj) {
        if (colorObj == null) {
            return "";
        }
        final Object rRaw = handles.core().colorRed().invoke(colorObj);
        final Object gRaw = handles.core().colorGreen().invoke(colorObj);
        final Object bRaw = handles.core().colorBlue().invoke(colorObj);
        final Object aRaw = handles.basicData().colorAlpha().invoke(colorObj);
        if (!(rRaw instanceof Number r)
                || !(gRaw instanceof Number g)
                || !(bRaw instanceof Number b)
                || !(aRaw instanceof Number a)) {
            return "";
        }
        final int ri = clampByte(r.floatValue());
        final int gi = clampByte(g.floatValue());
        final int bi = clampByte(b.floatValue());
        final int ai = clampByte(a.floatValue());
        return String.format(Locale.ROOT, "#%02X%02X%02X%02X", ri, gi, bi, ai);
    }

    private static String formatLabelColor(final HistoryDecoderRuntime handles, final Object labelColorObj) {
        if (labelColorObj == null) {
            return "";
        }
        final Object typeRaw = handles.basicData().labelColorLabelType().invoke(labelColorObj);
        final String typeName = typeRaw instanceof Enum<?> e
                ? HistoryEnumValueEncoder.encode(HistoryEnumValueEncoder.Domain.LABEL_COLOR_TYPE, e)
                : "";
        final String color =
                formatColor(handles, handles.core().labelColorColor().invoke(labelColorObj));
        final String custom = formatColor(
                handles, handles.basicData().labelColorCustomizedColor().invoke(labelColorObj));
        if (typeName.isEmpty() && color.isEmpty() && custom.isEmpty()) {
            return "";
        }
        final List<String> parts = new ArrayList<>(3);
        if (!typeName.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("LABEL_COLOR_TYPE", typeName));
        }
        if (!color.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("LABEL_COLOR_COLOR", color));
        }
        if (!custom.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("LABEL_COLOR_CUSTOM", custom));
        }
        return encodeSummaryParts(parts);
    }

    private static String formatVector2(final HistoryDecoderRuntime handles, final Object vecObj) {
        if (vecObj == null) {
            return "";
        }
        final Object xRaw = handles.core().vectorX().invoke(vecObj);
        final Object yRaw = handles.core().vectorY().invoke(vecObj);
        if (!(xRaw instanceof Number xNum) || !(yRaw instanceof Number yNum)) {
            return "";
        }
        final float x = normalizeZero(xNum.floatValue());
        final float y = normalizeZero(yNum.floatValue());
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            return "";
        }
        return x + "," + y;
    }

    private static String formatClipGuidList(final HistoryDecoderRuntime handles, final Object listObj) {
        if (!(listObj instanceof Collection<?> list) || list.isEmpty()) {
            return "";
        }
        final StringBuilder sb = new StringBuilder();
        int included = 0;
        for (final Object item : list) {
            if (included >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            final String guid = guidValue(handles, item);
            if (!guid.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(guid);
                included++;
            }
        }
        if (list.size() > NativeHistoryDecodeContext.MAX_NODES) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append('+').append(list.size() - NativeHistoryDecodeContext.MAX_NODES);
        }
        return sb.toString();
    }

    private static String formatImageCanvas(final HistoryDecoderRuntime handles, final Object canvas) {
        if (canvas == null) {
            return "";
        }
        final Object w = handles.basicData().imageCanvasWidth().invoke(canvas);
        final Object h = handles.basicData().imageCanvasHeight().invoke(canvas);
        final String bg =
                formatColor(handles, handles.basicData().imageCanvasBackground().invoke(canvas));
        if (!(w instanceof Integer wi) || !(h instanceof Integer hi)) {
            return "";
        }
        final String sizeToken = HistoryVocabulary.encodeValueToken("IMAGE_SIZE", wi.toString(), hi.toString());
        if (bg.isEmpty()) {
            return sizeToken;
        }
        return HistoryVocabulary.encodeValueToken(
                "SUMMARY_LIST", List.of(sizeToken, HistoryVocabulary.encodeValueToken("CANVAS_BACKGROUND", bg)));
    }

    private static String formatMovieInfo(final HistoryDecoderRuntime handles, final Object info) {
        if (info == null) {
            return "";
        }
        final Object w = handles.basicData().movieInfoWidth().invoke(info);
        final Object h = handles.basicData().movieInfoHeight().invoke(info);
        final Object fps = handles.basicData().movieInfoFps().invoke(info);
        final Object duration = handles.basicData().movieInfoDuration().invoke(info);
        final Object start = handles.basicData().movieInfoStartFrame().invoke(info);
        final Object loop = handles.basicData().movieInfoLoopMotion().invoke(info);
        final Object wsStart = handles.basicData().movieInfoWorkspaceStart().invoke(info);
        final Object wsEnd = handles.basicData().movieInfoWorkspaceEnd().invoke(info);
        if (!(w instanceof Integer wi) || !(h instanceof Integer hi) || !(fps instanceof Number fpsNum)) {
            return "";
        }
        final String loopToken = loop instanceof Boolean b
                ? HistoryVocabulary.encodeBoolean(b)
                : HistoryVocabulary.encodeValueToken("UNKNOWN");
        final List<String> parts = new ArrayList<>();
        parts.add(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", Integer.toString(wi), Integer.toString(hi)));
        parts.add(HistoryVocabulary.encodeValueToken("DOMAIN_FPS", Double.toString(fpsNum.doubleValue())));
        parts.add(HistoryVocabulary.encodeValueToken("DOMAIN_DURATION", formatNullableMovieNumber(duration)));
        parts.add(HistoryVocabulary.encodeValueToken("DOMAIN_START", formatNullableMovieNumber(start)));
        parts.add(HistoryVocabulary.encodeValueToken("MOVIE_LOOP", loopToken));
        if (wsStart != null || wsEnd != null) {
            parts.add(HistoryVocabulary.encodeValueToken(
                    "MOVIE_WORK_SPACE", formatNullableMovieNumber(wsStart), formatNullableMovieNumber(wsEnd)));
        }
        return HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    private static String formatTextureUvData(final HistoryDecoderRuntime handles, final Object uv) {
        if (uv == null) {
            return "";
        }
        return HistoryVocabulary.encodeValueToken(
                "SUMMARY_LIST",
                List.of(
                        HistoryVocabulary.encodeValueToken(
                                "TEXTURE_UV_RANGE",
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataInStart()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataRepeatStart()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataRepeatEnd()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataOutEnd()
                                        .invoke(uv))),
                        HistoryVocabulary.encodeValueToken(
                                "TEXTURE_UV_PROFILE",
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataUp()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataUpInter()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataCenter()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataDownInter()
                                        .invoke(uv)),
                                formatFloatObj(handles.basicData()
                                        .artPathTextureUvDataDown()
                                        .invoke(uv)))));
    }

    private static String formatFixWidthData(final HistoryDecoderRuntime handles, final Object fw) {
        if (fw == null) {
            return "";
        }
        return HistoryVocabulary.encodeValueToken(
                "FIX_WIDTH_RANGE",
                formatFloatObj(
                        handles.basicData().artPathFixWidthDataUpFixedWidth().invoke(fw)),
                formatFloatObj(
                        handles.basicData().artPathFixWidthDataDownFixedWidth().invoke(fw)));
    }

    private static String formatSpriteData(final HistoryDecoderRuntime handles, final Object sprite) {
        if (sprite == null) {
            return "";
        }
        final String density =
                formatFloatObj(handles.basicData().artPathSpriteDataDensity().invoke(sprite));
        final String mag = formatFloatObj(
                handles.basicData().artPathSpriteDataUseTextureMagnification().invoke(sprite));
        final String atlasSize = formatIntArraySummary(
                handles.basicData().artPathSpriteDataAtlasSizeInfo().invoke(sprite));
        final String atlasUv = formatFloatArraySummary(
                handles.basicData().artPathSpriteDataAtlasUvInfo().invoke(sprite));
        final List<String> parts = new ArrayList<>(4);
        parts.add(HistoryVocabulary.encodeValueToken("SPRITE_DENSITY", density));
        parts.add(HistoryVocabulary.encodeValueToken("SPRITE_MAGNIFICATION", mag));
        if (!atlasSize.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("SPRITE_ATLAS_SIZE", atlasSize));
        }
        if (!atlasUv.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("SPRITE_ATLAS_UV", atlasUv));
        }
        return encodeSummaryParts(parts);
    }

    private static String formatFormEditEffect(final HistoryDecoderRuntime handles, final Object effect) {
        if (effect == null) {
            return "";
        }
        if (!handles.core().hasFormEditApply()) {
            throw HistoryDecoderRuntime.missing(FORM_EDIT_APPLY);
        }
        if (!handles.core().hasFormEditLocal()) {
            throw HistoryDecoderRuntime.missing(FORM_EDIT_LOCAL);
        }
        if (!handles.core().hasFormEditFlatten()) {
            throw HistoryDecoderRuntime.missing(FORM_EDIT_FLATTEN);
        }
        final Object applyRaw = handles.core().formEditApply().invoke(effect);
        final Object localRaw = handles.core().formEditLocal().invoke(effect);
        final Object flattenRaw = handles.core().formEditFlatten().invoke(effect);
        if (!(applyRaw instanceof Boolean apply)
                || !(localRaw instanceof Boolean local)
                || !(flattenRaw instanceof Boolean flatten)) {
            return "";
        }
        return HistoryVocabulary.encodeValueToken(
                "FORM_EDIT_EFFECT_SUMMARY",
                HistoryVocabulary.encodeBoolean(apply),
                HistoryVocabulary.encodeBoolean(local),
                HistoryVocabulary.encodeBoolean(flatten));
    }

    private static String formatTextureInput(final HistoryDecoderRuntime handles, final Object texInput) {
        if (texInput == null) {
            return "";
        }
        final Object stateRaw =
                handles.basicData().artPathBrushTextureInputTextureState().invoke(texInput);
        final Object colorRaw =
                handles.basicData().artPathBrushTextureInputColorComposition().invoke(texInput);
        final Object inputsRaw =
                handles.basicData().artPathBrushTextureInputInputs().invoke(texInput);
        final String state =
                HistoryEnumValueEncoder.encodeOrUnknown(HistoryEnumValueEncoder.Domain.TEXTURE_STATE, stateRaw);
        final String color =
                HistoryEnumValueEncoder.encodeOrUnknown(HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION, colorRaw);
        final int count = inputsRaw instanceof Collection<?> c ? c.size() : 0;
        return HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_SUMMARY", state, color, Integer.toString(count));
    }

    private static Object readPost(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final boolean useLivePost,
            final String liveMethodAlias,
            final String payloadFieldAlias,
            final Object postHolder) {
        return useLivePost
                ? handles.catalogMethod(liveMethodAlias).invoke(postHolder)
                : readMember(resolver, handles, payloadFieldAlias, postHolder);
    }

    private static Object readMember(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final String alias,
            final Object instance) {
        return resolver.verifiedSelector(alias).kind() == StaticSelector.Kind.FIELD
                ? handles.catalogField(alias).read(instance)
                : handles.catalogMethod(alias).invoke(instance);
    }

    /** Declarative descriptor binding one host undo field + live getter to a semantic property and codec. */
    record BasicDataFieldDescriptor(
            String property,
            String hostFieldName,
            String undoAlias,
            String liveAlias,
            BasicDataValueCodec codec,
            Set<String> extraAliases,
            String liveInstanceGuardAlias) {}

    /** Package-private coverage metadata for one {@code *_forUndo} / {@code *_forundo} payload class. */
    record PayloadFieldCoverage(Set<String> boundHostFields, Map<String, String> ignoredHostFields) {}

    /** Value codecs that compare and format bounded semantic values without invoking host {@code toString()}. */
    enum BasicDataValueCodec {
        STRING {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                compareString(changes, property, beforeRaw, afterRaw);
            }
        },
        NULLABLE_STRING {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        ModelTargetProjection.semanticString(beforeRaw),
                        ModelTargetProjection.semanticString(afterRaw));
            }
        },
        BOOLEAN {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                compareBoolean(changes, property, beforeRaw, afterRaw);
            }
        },
        INTEGER {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                if (!(beforeRaw instanceof Integer left) || !(afterRaw instanceof Integer right)) {
                    return;
                }
                if (Objects.equals(left, right)) {
                    return;
                }
                changes.add(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of(Integer.toString(left)),
                        Optional.of(Integer.toString(right)),
                        OBJECT_CONTEXT));
            }
        },
        NULLABLE_INTEGER {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final Integer left = beforeRaw instanceof Integer value ? value : null;
                final Integer right = afterRaw instanceof Integer value ? value : null;
                if (Objects.equals(left, right)) {
                    return;
                }
                addChangeIfDifferent(
                        changes,
                        property,
                        left == null ? "" : Integer.toString(left),
                        right == null ? "" : Integer.toString(right));
            }
        },
        FLOAT {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                if (!(beforeRaw instanceof Number leftNum) || !(afterRaw instanceof Number rightNum)) {
                    return;
                }
                final float left = leftNum.floatValue();
                final float right = rightNum.floatValue();
                if (!Float.isFinite(left) || !Float.isFinite(right) || Float.compare(left, right) == 0) {
                    return;
                }
                changes.add(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of(Float.toString(left)),
                        Optional.of(Float.toString(right)),
                        OBJECT_CONTEXT));
            }
        },
        ENUM {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final HistoryEnumValueEncoder.Domain domain = enumDomainForProperty(property);
                final String before = beforeRaw instanceof Enum<?> value
                        ? (domain != null
                                ? HistoryEnumValueEncoder.encode(domain, value)
                                : HistoryEnumValueEncoder.encodeByHostClassOrUnknown(value))
                        : "";
                final String after = afterRaw instanceof Enum<?> value
                        ? (domain != null
                                ? HistoryEnumValueEncoder.encode(domain, value)
                                : HistoryEnumValueEncoder.encodeByHostClassOrUnknown(value))
                        : "";
                addChangeIfDifferent(changes, property, before, after);
            }
        },
        GUID {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(changes, property, guidValue(handles, beforeRaw), guidValue(handles, afterRaw));
            }
        },
        ID {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final String before = idValue(handles, ID_VALUE, beforeRaw);
                final String after = idValue(handles, ID_VALUE, afterRaw);
                if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
                    return;
                }
                addChangeIfDifferent(changes, property, before, after);
            }
        },
        PART_ID {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final String before = idValue(handles, PART_ID_VALUE, beforeRaw);
                final String after = idValue(handles, PART_ID_VALUE, afterRaw);
                if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
                    return;
                }
                addChangeIfDifferent(changes, property, before, after);
            }
        },
        TRACK_REF {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final Object beforeGuid = beforeRaw == null
                        ? null
                        : handles.core().trackSourceGuid().invoke(beforeRaw);
                final Object afterGuid = afterRaw == null
                        ? null
                        : handles.core().trackSourceGuid().invoke(afterRaw);
                addChangeIfDifferent(changes, property, guidValue(handles, beforeGuid), guidValue(handles, afterGuid));
            }
        },
        TARGET_OBJECT_ID {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final Object beforeId = beforeRaw == null
                        ? null
                        : handles.core().controllableSourceId().invoke(beforeRaw);
                final Object afterId = afterRaw == null
                        ? null
                        : handles.core().controllableSourceId().invoke(afterRaw);
                addChangeIfDifferent(
                        changes, property, idValue(handles, ID_VALUE, beforeId), idValue(handles, ID_VALUE, afterId));
            }
        },
        CLIP_GUID_LIST {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatClipGuidList(handles, beforeRaw),
                        formatClipGuidList(handles, afterRaw));
            }
        },
        COLOR {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatColor(handles, beforeRaw), formatColor(handles, afterRaw));
            }
        },
        LABEL_COLOR {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatLabelColor(handles, beforeRaw), formatLabelColor(handles, afterRaw));
            }
        },
        VECTOR2 {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatVector2(handles, beforeRaw), formatVector2(handles, afterRaw));
            }
        },
        LONG_ARRAY_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatLongArraySummary(beforeRaw), formatLongArraySummary(afterRaw));
            }
        },
        FLOAT_ARRAY_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatFloatArraySummary(beforeRaw), formatFloatArraySummary(afterRaw));
            }
        },
        INT_STRING_MAP_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatIntStringMapSummary(beforeRaw), formatIntStringMapSummary(afterRaw));
            }
        },
        INT_LIST_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatIntListSummary(beforeRaw, NativeHistoryDecodeContext.MAX_NODES),
                        formatIntListSummary(afterRaw, NativeHistoryDecodeContext.MAX_NODES));
            }
        },
        IMAGE_CANVAS {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatImageCanvas(handles, beforeRaw), formatImageCanvas(handles, afterRaw));
            }
        },
        MOVIE_INFO {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatMovieInfo(handles, beforeRaw), formatMovieInfo(handles, afterRaw));
            }
        },
        TEXTURE_UV_DATA {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatTextureUvData(handles, beforeRaw),
                        formatTextureUvData(handles, afterRaw));
            }
        },
        FIX_WIDTH_DATA {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatFixWidthData(handles, beforeRaw),
                        formatFixWidthData(handles, afterRaw));
            }
        },
        SPRITE_DATA {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatSpriteData(handles, beforeRaw), formatSpriteData(handles, afterRaw));
            }
        },
        TEXTURE_INPUT {
            @Override
            void compare(
                    final HistoryDecoderRuntime handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatTextureInput(handles, beforeRaw),
                        formatTextureInput(handles, afterRaw));
            }
        };

        void compare(
                final VerifiedMemberResolver resolver,
                final List<HistoryChange> changes,
                final String property,
                final Object beforeRaw,
                final Object afterRaw) {
            HistoryDecoderRuntime.withHandles(resolver, handles -> {
                compare(handles, changes, property, beforeRaw, afterRaw);
                return null;
            });
        }

        abstract void compare(
                HistoryDecoderRuntime handles,
                List<HistoryChange> changes,
                String property,
                Object beforeRaw,
                Object afterRaw);
    }

    private record FormScopeSummary(int targets, int keyframes, boolean truncated) {}

    private enum PostStateKind {
        REDO,
        LIVE,
        UNAVAILABLE,
        UNSUPPORTED_VALUE
    }

    private record PostState(PostStateKind kind, Object holder) {
        static PostState fromRedo(final Object redo) {
            return new PostState(PostStateKind.REDO, redo);
        }

        static PostState fromLive(final Object live) {
            return new PostState(PostStateKind.LIVE, live);
        }

        static PostState unavailable() {
            return new PostState(PostStateKind.UNAVAILABLE, null);
        }

        static PostState unsupportedValue() {
            return new PostState(PostStateKind.UNSUPPORTED_VALUE, null);
        }

        boolean useLivePost() {
            return kind == PostStateKind.LIVE;
        }
    }

    @FunctionalInterface
    private interface PayloadDecoder {
        NativeHistoryDecodeResult decode(
                Object entry,
                String label,
                Object target,
                Object undo,
                Object redo,
                NativeHistoryDecodeContext context);
    }

    private record PayloadHandler(String classAlias, Set<String> requiredAliases, PayloadDecoder decoder) {}
}
