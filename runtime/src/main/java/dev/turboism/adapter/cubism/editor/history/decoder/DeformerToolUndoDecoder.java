package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Decodes verified auto-face, auto-yure, and deformer original-shape undo entries using passive
 * getters and read-only field access only.
 */
final class DeformerToolUndoDecoder implements NativeHistoryDecoder {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String ORIGINAL_SHAPE_NO_CHANGE = "history.detail.original-shape-no-change";
    private static final String UNDOABLE_CAN_REDO = "cubism.editor-history.semantic.undoable.can-redo";

    private static final String AUTO_FACE_CLASS = "cubism.editor-history.semantic.auto-face-slider.class";
    private static final String AUTO_FACE_OBJ = "cubism.editor-history.semantic.auto-face-slider.obj";
    private static final String AUTO_FACE_SLIDER = "cubism.editor-history.semantic.auto-face-slider.slider";
    private static final String AUTO_FACE_SLIDER_VALUE = "cubism.editor-history.semantic.auto-face-slider.slider-value";

    private static final String AUTO_YURE_MANAGER_CLASS = "cubism.editor-history.semantic.auto-yure-manager.class";
    private static final String AUTO_YURE_MANAGER_DEFORMER =
            "cubism.editor-history.semantic.auto-yure-manager.deformer";
    private static final String AUTO_YURE_MANAGER_UNDO_STATUS =
            "cubism.editor-history.semantic.auto-yure-manager.undo-status";
    private static final String AUTO_YURE_MANAGER_REDO_STATUS =
            "cubism.editor-history.semantic.auto-yure-manager.redo-status";
    private static final String AUTO_YURE_MANAGER_PARAMETER =
            "cubism.editor-history.semantic.auto-yure-manager.parameter";
    private static final String WARP_DEFORMER_SOURCE = "cubism.editor-history.semantic.warp-deformer.source";
    private static final String PARAMETER_ID = "cubism.editor-model.parameter.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String AUTO_YURE_CONFIG_SYNC = "cubism.editor-model.auto-yure-config.sync-left-right";
    private static final String AUTO_YURE_CONFIG_ROOT_DIR = "cubism.editor-model.auto-yure-config.root-direction";
    private static final String AUTO_YURE_CONFIG_FLIP = "cubism.editor-model.auto-yure-config.flip";

    private static final String AUTO_YURE_STATUS_CLASS = "cubism.editor-history.semantic.auto-yure-status.class";
    private static final String AUTO_YURE_STATUS_PARAM = "cubism.editor-history.semantic.auto-yure-status.parameter";
    private static final String AUTO_YURE_STATUS_UNDO_CONFIG =
            "cubism.editor-history.semantic.auto-yure-status.undo-config";
    private static final String AUTO_YURE_STATUS_REDO_CONFIG =
            "cubism.editor-history.semantic.auto-yure-status.redo-config";
    private static final String AUTO_YURE_STATUS_TARGET_EXTENSIONS =
            "cubism.editor-history.semantic.auto-yure-status.target-extensions";
    private static final String AUTO_YURE_STATUS_CONFIG_ENTRIES =
            "cubism.editor-history.semantic.auto-yure-status-config.entries";
    private static final String AUTO_YURE_STATUS_CONFIG_ENABLED =
            "cubism.editor-history.semantic.auto-yure-status-config.enabled";
    private static final String AUTO_YURE_STATUS_CONFIG_SYNC =
            "cubism.editor-history.semantic.auto-yure-status-config.sync-left-right";
    private static final String AUTO_YURE_STATUS_CONFIG_ROOT_DIR =
            "cubism.editor-history.semantic.auto-yure-status-config.root-direction";
    private static final String AUTO_YURE_STATUS_CONFIG_FLIP =
            "cubism.editor-history.semantic.auto-yure-status-config.flip";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String ORIGINAL_SHAPE_CLASS = "cubism.editor-history.semantic.deformer-original-shape.class";
    private static final String ORIGINAL_SHAPE_DEFORMER =
            "cubism.editor-history.semantic.deformer-original-shape.deformer";
    private static final String ORIGINAL_SHAPE_UNDO_BACKUP =
            "cubism.editor-history.semantic.deformer-original-shape.undo-backup";
    private static final String ORIGINAL_SHAPE_REDO_BACKUP =
            "cubism.editor-history.semantic.deformer-original-shape.redo-backup";
    private static final String ORIGINAL_SHAPE_BACKUP_POSITIONS =
            "cubism.editor-history.semantic.deformer-original-shape.backup-positions";
    private static final String ORIGINAL_SHAPE_BACKUP_AUTO_REFRESH =
            "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh";
    private static final String ORIGINAL_SHAPE_BACKUP_CREATION_METHOD =
            "cubism.editor-history.semantic.deformer-original-shape.backup-creation-method";
    private static final String ORIGINAL_SHAPE_BACKUP_AVAILABLE =
            "cubism.editor-history.semantic.deformer-original-shape.backup-available";
    private static final String PARAMETER_CONTROLLABLE_SOURCE_EXTENSIONS =
            "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String ORIGINAL_SHAPE_EXTENSION_CLASS =
            "cubism.editor-history.semantic.deformer-original-shape.extension-class";
    private static final String ORIGINAL_SHAPE_EXTENSION_ORIGINAL_SHAPE =
            "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape";

    private enum LiveReadStatus {
        PRESENT,
        ABSENT,
        UNAVAILABLE
    }

    private record LiveReadResult(LiveReadStatus status, Object shape) {
        private static final LiveReadResult ABSENT = new LiveReadResult(LiveReadStatus.ABSENT, null);
        private static final LiveReadResult UNAVAILABLE = new LiveReadResult(LiveReadStatus.UNAVAILABLE, null);

        private static LiveReadResult present(final Object shape) {
            return new LiveReadResult(LiveReadStatus.PRESENT, shape);
        }

        private static LiveReadResult absent() {
            return ABSENT;
        }

        private static LiveReadResult unavailable() {
            return UNAVAILABLE;
        }
    }

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                AUTO_FACE_CLASS,
                EditorHistorySemanticSelectorContract.AUTO_FACE_SLIDER_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) -> decodeAutoFace(entry, context.boundedLabel(label), context),
                WriterFootprint.writer(DeformerToolUndoDecoder::collectAutoFaceWriterTargets));
        registrar.register(
                AUTO_YURE_MANAGER_CLASS,
                EditorHistorySemanticSelectorContract.AUTO_YURE_MANAGER_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAutoYureManager(context.resolver(), entry, context.boundedLabel(label)),
                WriterFootprint.knownLeaf());
        registrar.register(
                AUTO_YURE_STATUS_CLASS,
                EditorHistorySemanticSelectorContract.AUTO_YURE_STATUS_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAutoYureStatus(context.resolver(), entry, context.boundedLabel(label)),
                WriterFootprint.knownLeaf());
        registrar.register(
                ORIGINAL_SHAPE_CLASS,
                EditorHistorySemanticSelectorContract.DEFORMER_ORIGINAL_SHAPE_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeOriginalShape(entry, context.boundedLabel(label), context),
                WriterFootprint.writer(DeformerToolUndoDecoder::collectOriginalShapeWriterTargets));
    }

    private static void collectAutoFaceWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        final Object controller = safeInvoke(resolver, handles, AUTO_FACE_OBJ, entry);
        if (controller == null) {
            collector.withholdSelf();
            return;
        }
        collector.recordTarget(controller, WriterFootprint.TargetScope.AUTO_FACE_SLIDER);
    }

    private static void collectOriginalShapeWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        final Object deformer = safeInvoke(resolver, handles, ORIGINAL_SHAPE_DEFORMER, entry);
        if (deformer == null) {
            collector.withholdSelf();
            return;
        }
        collector.recordTarget(deformer, WriterFootprint.TargetScope.ORIGINAL_SHAPE);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isAutoFace(resolver, entry)
                || isAutoYureManager(resolver, entry)
                || isAutoYureStatus(resolver, entry)
                || isOriginalShape(resolver, entry);
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final String boundedLabel = context.boundedLabel(label);
        if (isAutoFace(resolver, entry)) {
            return decodeAutoFace(entry, boundedLabel, context);
        }
        if (isAutoYureManager(resolver, entry)) {
            return decodeAutoYureManager(resolver, entry, boundedLabel);
        }
        if (isAutoYureStatus(resolver, entry)) {
            return decodeAutoYureStatus(resolver, entry, boundedLabel);
        }
        return decodeOriginalShape(entry, boundedLabel, context);
    }

    private static NativeHistoryDecodeResult decodeAutoFace(
            final Object entry, final String label, final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        return HistoryDecoderRuntime.withHandles(resolver, handles -> {
            final Object rawBefore = handles.structure().autoFaceSliderBefore().invoke(entry);
            final Object rawAfter = handles.structure().autoFaceSliderAfter().invoke(entry);
            final Optional<String> before =
                    rawBefore instanceof Integer value ? Optional.of(Integer.toString(value)) : Optional.empty();
            final Optional<String> after;
            if (rawAfter instanceof Integer value) {
                after = Optional.of(Integer.toString(value));
            } else if (context.mayReadLiveTarget(entry)) {
                after = readLiveAutoFaceSliderValue(resolver, handles, entry);
            } else {
                after = Optional.empty();
            }
            final HistoryTarget target = new HistoryTarget("AUTO_FACE_DEFORMER", Optional.empty(), Optional.empty());
            if (after.isEmpty()) {
                return postStateUnavailable(label, target);
            }
            return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                    label,
                    HistoryOrigin.hostUnattributed(),
                    target,
                    "sliderValue",
                    before,
                    after,
                    new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
        });
    }

    private static NativeHistoryDecodeResult decodeAutoYureManager(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final Object rawDeformer = safeInvoke(resolver, AUTO_YURE_MANAGER_DEFORMER, entry);
        final Object rawSource = rawDeformer == null ? null : safeInvoke(resolver, WARP_DEFORMER_SOURCE, rawDeformer);
        final Optional<HistoryTarget> resolved = safeResolveModelTarget(resolver, rawSource);
        final Optional<String> paramId = resolveParameterId(resolver, entry);
        final HistoryTarget target =
                resolved.orElseGet(() -> new HistoryTarget("AUTO_YURE", paramId, Optional.empty()));
        final String property = resolved.isPresent() ? "autoYureConfig" : "config";

        final Object rawBefore = safeInvoke(resolver, AUTO_YURE_MANAGER_UNDO_STATUS, entry);
        final Object rawAfter = safeInvoke(resolver, AUTO_YURE_MANAGER_REDO_STATUS, entry);
        final Optional<String> before = summarizeAutoYureConfig(resolver, rawBefore, paramId);
        final Optional<String> after = summarizeAutoYureConfig(resolver, rawAfter, paramId);

        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label,
                HistoryOrigin.hostUnattributed(),
                target,
                property,
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static NativeHistoryDecodeResult decodeAutoYureStatus(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final Object rawParamGuid = safeInvoke(resolver, AUTO_YURE_STATUS_PARAM, entry);
        final String guid = rawParamGuid == null
                ? ""
                : ModelTargetProjection.semanticString(safeInvoke(resolver, GUID_VALUE, rawParamGuid));
        final HistoryTarget target =
                new HistoryTarget("AUTO_YURE", guid.isEmpty() ? Optional.empty() : Optional.of(guid), Optional.empty());

        final Object rawExtensions = safeInvoke(resolver, AUTO_YURE_STATUS_TARGET_EXTENSIONS, entry);
        final Optional<Integer> targetCount =
                rawExtensions instanceof List<?> list ? Optional.of(list.size()) : Optional.empty();
        final Object rawBefore = safeInvoke(resolver, AUTO_YURE_STATUS_UNDO_CONFIG, entry);
        final Object rawAfter = safeInvoke(resolver, AUTO_YURE_STATUS_REDO_CONFIG, entry);
        final Optional<String> before = summarizeAutoYureStatusConfig(resolver, rawBefore, targetCount);
        final Optional<String> after = summarizeAutoYureStatusConfig(resolver, rawAfter, targetCount);

        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label,
                HistoryOrigin.hostUnattributed(),
                target,
                "config",
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static NativeHistoryDecodeResult decodeOriginalShape(
            final Object entry, final String label, final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object rawDeformerSource = safeInvoke(resolver, ORIGINAL_SHAPE_DEFORMER, entry);
        final Optional<HistoryTarget> resolved = safeResolveModelTarget(resolver, rawDeformerSource);
        final HistoryTarget target =
                resolved.orElseGet(() -> new HistoryTarget("DEFORMER", Optional.empty(), Optional.empty()));

        final Object rawBefore = safeReadField(resolver, ORIGINAL_SHAPE_UNDO_BACKUP, entry);
        final Object rawAfter = safeReadField(resolver, ORIGINAL_SHAPE_REDO_BACKUP, entry);
        final LiveReadResult postState;
        if (rawAfter != null) {
            postState = LiveReadResult.present(rawAfter);
        } else if (Boolean.TRUE.equals(readCanRedo(resolver, entry))) {
            postState = LiveReadResult.absent();
        } else if (context.mayReadLiveTarget(entry)) {
            postState = readLiveOriginalShape(resolver, rawDeformerSource);
        } else {
            postState = LiveReadResult.unavailable();
        }
        if (postState.status() == LiveReadStatus.UNAVAILABLE) {
            return postStateUnavailable(label, target);
        }
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        if (postState.status() == LiveReadStatus.ABSENT) {
            if (rawBefore == null) {
                return NativeHistoryDecodeResult.noChange(ORIGINAL_SHAPE_NO_CHANGE);
            }
            final Optional<String> before = summarizeOriginalShapeBackup(resolver, rawBefore);
            return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                    label,
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.REMOVE,
                            Optional.of(0),
                            Optional.of("originalShape"),
                            before,
                            Optional.empty(),
                            editContext)),
                    Optional.empty(),
                    Optional.empty()));
        }
        final Optional<String> after = summarizeOriginalShapeBackup(resolver, postState.shape());
        if (after.isEmpty()) {
            return postStateUnavailable(label, target);
        }
        if (rawBefore == null) {
            return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                    label,
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.ADD,
                            Optional.of(0),
                            Optional.of("originalShape"),
                            Optional.empty(),
                            after,
                            editContext)),
                    Optional.empty(),
                    Optional.empty()));
        }
        final Optional<String> before = summarizeOriginalShapeBackup(resolver, rawBefore);
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label, HistoryOrigin.hostUnattributed(), target, "originalShape", before, after, editContext));
    }

    private static Optional<String> readLiveAutoFaceSliderValue(
            final VerifiedMemberResolver resolver, final HistoryDecoderRuntime handles, final Object entry) {
        if (!resolver.hasAlias(AUTO_FACE_OBJ)
                || !resolver.hasAlias(AUTO_FACE_SLIDER)
                || !resolver.hasAlias(AUTO_FACE_SLIDER_VALUE)) {
            return Optional.empty();
        }
        try {
            final Object obj = handles.structure().autoFaceSliderObj().invoke(entry);
            if (obj == null) {
                return Optional.empty();
            }
            final Object slider = handles.structure().autoFaceSliderSlider().invoke(obj);
            if (slider == null) {
                return Optional.empty();
            }
            final Object rawValue =
                    handles.structure().autoFaceSliderSliderValue().invoke(slider);
            return rawValue instanceof Integer value ? Optional.of(Integer.toString(value)) : Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Boolean readCanRedo(final VerifiedMemberResolver resolver, final Object entry) {
        if (entry == null || !resolver.hasAlias(UNDOABLE_CAN_REDO)) {
            return null;
        }
        try {
            final Object raw = HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.structure().undoableCanRedo().invoke(entry));
            return raw instanceof Boolean value ? value : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static LiveReadResult readLiveOriginalShape(
            final VerifiedMemberResolver resolver, final Object rawDeformerSource) {
        if (rawDeformerSource == null
                || !resolver.hasAlias(PARAMETER_CONTROLLABLE_SOURCE_EXTENSIONS)
                || !resolver.hasAlias(ORIGINAL_SHAPE_EXTENSION_CLASS)
                || !resolver.hasAlias(ORIGINAL_SHAPE_EXTENSION_ORIGINAL_SHAPE)) {
            return LiveReadResult.unavailable();
        }
        try {
            return HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final Object rawExtensions = handles.structure()
                        .parameterControllableSourceExtensions()
                        .invoke(rawDeformerSource);
                if (!(rawExtensions instanceof List<?> extensions)) {
                    return LiveReadResult.unavailable();
                }
                final var extClass = handles.structure().deformerOriginalShapeExtensionClass();
                for (final Object ext : extensions) {
                    if (ext != null && extClass.isInstance(ext)) {
                        final Object shape = handles.structure()
                                .deformerOriginalShapeExtensionOriginalShape()
                                .invoke(ext);
                        return shape != null ? LiveReadResult.present(shape) : LiveReadResult.absent();
                    }
                }
                return LiveReadResult.absent();
            });
        } catch (RuntimeException unavailable) {
            return LiveReadResult.unavailable();
        }
    }

    private static NativeHistoryDecodeResult postStateUnavailable(final String label, final HistoryTarget target) {
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }

    private static Optional<String> summarizeAutoYureConfig(
            final VerifiedMemberResolver resolver, final Object config, final Optional<String> paramId) {
        if (config == null) {
            return Optional.empty();
        }
        final List<String> parts = new ArrayList<>(4);
        final Object sync = safeInvoke(resolver, AUTO_YURE_CONFIG_SYNC, config);
        if (sync instanceof Boolean b) {
            parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_SYNC", HistoryVocabulary.encodeBoolean(b)));
        }
        final Object rawRootDir = safeInvoke(resolver, AUTO_YURE_CONFIG_ROOT_DIR, config);
        if (rawRootDir != null) {
            parts.add(HistoryVocabulary.encodeValueToken(
                    "AUTO_YURE_ROOT",
                    HistoryEnumValueEncoder.encodeOrUnknown(
                            HistoryEnumValueEncoder.Domain.YURE_ROOT_DIRECTION, rawRootDir)));
        }
        final Object flip = safeInvoke(resolver, AUTO_YURE_CONFIG_FLIP, config);
        if (flip instanceof Boolean b) {
            parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_FLIP", HistoryVocabulary.encodeBoolean(b)));
        }
        paramId.ifPresent(id -> parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_PARAM", id)));
        return Optional.of(encodeSummaryParts(parts));
    }

    private static Optional<String> summarizeAutoYureStatusConfig(
            final VerifiedMemberResolver resolver, final Object config, final Optional<Integer> targetCount) {
        if (config == null) {
            return Optional.empty();
        }
        final List<String> parts = new ArrayList<>();
        final Object enabled = safeInvoke(resolver, AUTO_YURE_STATUS_CONFIG_ENABLED, config);
        if (enabled instanceof Boolean b) {
            parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_ENABLED", HistoryVocabulary.encodeBoolean(b)));
        }
        final Object sync = safeInvoke(resolver, AUTO_YURE_STATUS_CONFIG_SYNC, config);
        if (sync instanceof Boolean b) {
            parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_SYNC", HistoryVocabulary.encodeBoolean(b)));
        }
        final Object rawRootDir = safeInvoke(resolver, AUTO_YURE_STATUS_CONFIG_ROOT_DIR, config);
        if (rawRootDir != null) {
            parts.add(HistoryVocabulary.encodeValueToken(
                    "AUTO_YURE_ROOT",
                    HistoryEnumValueEncoder.encodeOrUnknown(
                            HistoryEnumValueEncoder.Domain.YURE_ROOT_DIRECTION, rawRootDir)));
        }
        final Object flip = safeInvoke(resolver, AUTO_YURE_STATUS_CONFIG_FLIP, config);
        if (flip instanceof Boolean b) {
            parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_FLIP", HistoryVocabulary.encodeBoolean(b)));
        }
        final Object entries = safeInvoke(resolver, AUTO_YURE_STATUS_CONFIG_ENTRIES, config);
        if (entries instanceof List<?> list) {
            parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_ENTRIES", Integer.toString(list.size())));
        }
        targetCount.ifPresent(
                count -> parts.add(HistoryVocabulary.encodeValueToken("AUTO_YURE_TARGETS", Integer.toString(count))));
        return Optional.of(encodeSummaryParts(parts));
    }

    private static Optional<String> summarizeOriginalShapeBackup(
            final VerifiedMemberResolver resolver, final Object backup) {
        if (backup == null) {
            return Optional.empty();
        }
        final List<String> parts = new ArrayList<>(4);
        final Object available = safeInvoke(resolver, ORIGINAL_SHAPE_BACKUP_AVAILABLE, backup);
        if (available instanceof Boolean b) {
            parts.add(
                    HistoryVocabulary.encodeValueToken("ORIGINAL_SHAPE_AVAILABLE", HistoryVocabulary.encodeBoolean(b)));
        }
        final Object autoRefresh = safeInvoke(resolver, ORIGINAL_SHAPE_BACKUP_AUTO_REFRESH, backup);
        if (autoRefresh instanceof Boolean b) {
            parts.add(HistoryVocabulary.encodeValueToken(
                    "ORIGINAL_SHAPE_AUTO_REFRESH", HistoryVocabulary.encodeBoolean(b)));
        }
        final Object rawMethod = safeInvoke(resolver, ORIGINAL_SHAPE_BACKUP_CREATION_METHOD, backup);
        if (rawMethod != null) {
            parts.add(HistoryVocabulary.encodeValueToken(
                    "ORIGINAL_SHAPE_METHOD",
                    HistoryEnumValueEncoder.encodeOrUnknown(
                            HistoryEnumValueEncoder.Domain.ORIGINAL_SHAPE_METHOD, rawMethod)));
        }
        final Object positions = safeInvoke(resolver, ORIGINAL_SHAPE_BACKUP_POSITIONS, backup);
        if (positions instanceof float[] coords) {
            parts.add(HistoryVocabulary.encodeValueToken("ORIGINAL_SHAPE_POSITIONS", Integer.toString(coords.length)));
        }
        return Optional.of(encodeSummaryParts(parts));
    }

    private static String encodeSummaryParts(final List<String> parts) {
        if (parts.isEmpty()) {
            return HistoryVocabulary.encodeValueToken("PRESENT");
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    private static Optional<String> resolveParameterId(final VerifiedMemberResolver resolver, final Object entry) {
        final Object rawParam = safeInvoke(resolver, AUTO_YURE_MANAGER_PARAMETER, entry);
        if (rawParam == null) {
            return Optional.empty();
        }
        final Object rawId = safeInvoke(resolver, PARAMETER_ID, rawParam);
        if (rawId == null) {
            return Optional.empty();
        }
        final String id = ModelTargetProjection.semanticString(safeInvoke(resolver, ID_VALUE, rawId));
        return id.isEmpty() ? Optional.empty() : Optional.of(id);
    }

    private static boolean isAutoFace(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.AUTO_FACE_SLIDER_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(AUTO_FACE_CLASS, entry));
    }

    private static boolean isAutoYureManager(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.AUTO_YURE_MANAGER_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(
                        resolver, handles -> handles.isExactClass(AUTO_YURE_MANAGER_CLASS, entry));
    }

    private static boolean isAutoYureStatus(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.AUTO_YURE_STATUS_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(
                        resolver, handles -> handles.isExactClass(AUTO_YURE_STATUS_CLASS, entry));
    }

    private static boolean isOriginalShape(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.DEFORMER_ORIGINAL_SHAPE_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(
                        resolver, handles -> handles.isExactClass(ORIGINAL_SHAPE_CLASS, entry));
    }

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return HistoryDecoderRuntime.withHandles(
                    resolver, handles -> safeInvoke(resolver, handles, alias, receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Object safeInvoke(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final String alias,
            final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return handles.catalogMethod(alias).invoke(receiver);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Object safeReadField(
            final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.catalogField(alias).read(receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Optional<HistoryTarget> safeResolveModelTarget(
            final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        try {
            return ModelTargetProjection.resolve(resolver, source);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}
