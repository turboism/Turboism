package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatValue;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readStaticField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Metadata-driven read-only Tier-2 decoder covering all 41 legacy-ui Swing {@code UndoableEdit}
 * classes using verified class, field-role, and summary selectors from
 * {@code editor-swing-history.json}.
 *
 * <p>Zero host class, method, or field symbols are hardcoded here: the class-to-slot-role table is
 * derived dynamically from {@link VerifiedMemberResolver#verifiedSelectors()} and authorized per
 * edit class before reading.</p>
 */
final class SwingLegacyUiUndoDecoder {

    private static final String LEGACY_UI_PREFIX = EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX + "legacy-ui.";
    private static final String CLASS_SUFFIX = ".class";
    private static final String FIELD_MARKER = ".slot-";

    static final String DIAGNOSTIC_BEFORE_UNAVAILABLE = "history.swing.legacy-ui.before-unavailable";
    static final String DIAGNOSTIC_FIELDS_UNAVAILABLE = "history.swing.legacy-ui.fields-unavailable";
    static final String DIAGNOSTIC_OPAQUE_VALUE = "history.swing.legacy-ui.opaque-value";

    private static final String SLUG_COLOR_PARAM_EDIT = "jp-live2d-cubism-a-u-c";
    private static final String SLUG_POINT_SHAPE_FILL_EDIT = "jp-live2d-cubism-f-cap-b";
    private static final String SLUG_TEXTURE_IMAGE_EDIT = "jp-live2d-cubism-ui-u-c-d";
    private static final Set<String> DIRECT_TARGET_LAZY_SLUGS = Set.of(
            "jp-live2d-cubism-f-cap-h",
            "jp-live2d-cubism-f-cap-i",
            "jp-live2d-cubism-f-cap-j",
            "jp-live2d-cubism-f-d",
            "jp-live2d-cubism-ui-cap-a-g-g");
    private static final Set<String> LAZY_REF_SLUGS = Set.of(
            SLUG_COLOR_PARAM_EDIT,
            SLUG_POINT_SHAPE_FILL_EDIT,
            SLUG_TEXTURE_IMAGE_EDIT,
            "jp-live2d-cubism-f-cap-h",
            "jp-live2d-cubism-f-cap-i",
            "jp-live2d-cubism-f-cap-j",
            "jp-live2d-cubism-f-d",
            "jp-live2d-cubism-ui-cap-a-g-g");
    private static final Set<String> COLOR_PARAM_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.LEGACY_UI_APP_REGISTRY_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_REGISTRY_LOOKUP_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_COLOR_PARAM_GET_COLOR_ALIAS);
    private static final Set<String> POINT_SHAPE_FILL_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_PAINT_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_STROKE_COLOR_ALIAS);
    private static final Set<String> TEXTURE_IMAGE_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_EDITOR_CONTROLLER_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_CONTROLLER_MANAGER_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_MANAGER_PAGES_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_PAGE_IMAGE_ALIAS,
            EditorSwingHistorySliceLoader.LEGACY_UI_LD_IMAGE_BUFFERED_IMAGE_ALIAS);

    private static final Map<VerifiedMemberResolver, Map<String, LegacyEditDescriptor>> CACHE = new WeakHashMap<>();

    enum SlotRole {
        TARGET,
        BEFORE,
        AFTER,
        COUNT,
        FLAG,
        DELEGATE,
        ADD_FLAG,
        ADD_ONLY_FLAG,
        ADD_TARGET,
        RESET_FALSE,
        INVOLUTION,
        OPAQUE;

        static SlotRole fromToken(final String token) {
            if (token == null || token.isBlank()) {
                return OPAQUE;
            }
            return switch (token.toLowerCase(Locale.ROOT)) {
                case "target" -> TARGET;
                case "before" -> BEFORE;
                case "after" -> AFTER;
                case "count" -> COUNT;
                case "flag" -> FLAG;
                case "delegate" -> DELEGATE;
                case "add-flag" -> ADD_FLAG;
                case "add-only-flag" -> ADD_ONLY_FLAG;
                case "add-target" -> ADD_TARGET;
                case "reset-false" -> RESET_FALSE;
                case "involution" -> INVOLUTION;
                default -> OPAQUE;
            };
        }
    }

    private record LegacySlot(int order, String alias, SlotRole role) {}

    private record LegacyEditDescriptor(
            String classAlias, String slug, List<LegacySlot> slots, Set<String> requiredAliases) {}

    static Set<String> declaredTargetTypes() {
        return Set.of("LEGACY_UI_EDIT");
    }

    static Set<String> declaredProperties() {
        return Set.of("legacyUiState");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(DIAGNOSTIC_BEFORE_UNAVAILABLE, DIAGNOSTIC_FIELDS_UNAVAILABLE, DIAGNOSTIC_OPAQUE_VALUE);
    }

    void registerExactRoutes(
            final VerifiedMemberResolver resolver, final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        for (final LegacyEditDescriptor descriptor : descriptorIndex(resolver).values()) {
            if (descriptor.slots().isEmpty()) {
                continue;
            }
            if (LAZY_REF_SLUGS.contains(descriptor.slug())) {
                registrar.registerContextual(
                        descriptor.classAlias(),
                        descriptor.requiredAliases(),
                        (r, edit, label, context) -> Optional.of(decodeDescriptor(r, edit, label, context, descriptor)),
                        (r, edit, collector) -> extractLazyTarget(r, edit, descriptor, collector));
            } else {
                registrar.register(
                        descriptor.classAlias(),
                        descriptor.requiredAliases(),
                        (r, edit, label) -> Optional.of(
                                decodeDescriptor(r, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION, descriptor)
                                        .detail()));
            }
        }
    }

    private static void extractLazyTarget(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final LegacyEditDescriptor descriptor,
            final SwingUndoDecoderRegistry.LiveTargetCollector collector) {
        final String slug = descriptor.slug();
        if (SLUG_TEXTURE_IMAGE_EDIT.equals(slug)) {
            Object textureEditor = null;
            Object rawIndex = null;
            for (final LegacySlot slot : descriptor.slots()) {
                if (slot.order() == 6) {
                    textureEditor = readField(resolver, slot.alias(), edit).orElse(null);
                } else if (slot.order() == 5) {
                    rawIndex = readField(resolver, slot.alias(), edit).orElse(null);
                }
            }
            if (textureEditor != null && rawIndex instanceof Integer pageIndex && pageIndex >= 0) {
                collector.recordComposite(textureEditor, pageIndex);
            }
            return;
        }
        for (final LegacySlot slot : descriptor.slots()) {
            if (slot.role() != SlotRole.TARGET) {
                continue;
            }
            final Optional<Object> rawTarget = readField(resolver, slot.alias(), edit);
            if (rawTarget.isPresent()) {
                if (SLUG_COLOR_PARAM_EDIT.equals(slug)) {
                    collector.recordValue(SLUG_COLOR_PARAM_EDIT, rawTarget.orElseThrow());
                } else {
                    collector.recordIdentity(rawTarget.orElseThrow());
                }
                return;
            }
        }
    }

    Optional<Object> readDelegate(final VerifiedMemberResolver resolver, final Object edit) {
        final Class<?> editClass = edit.getClass();
        if (editClass.getClassLoader() != resolver.hostClassLoader()) {
            return Optional.empty();
        }
        final String internalName = editClass.getName().replace('.', '/');
        final LegacyEditDescriptor descriptor = descriptorIndex(resolver).get(internalName);
        if (descriptor == null || descriptor.slots().isEmpty() || !authorized(resolver, descriptor.requiredAliases())) {
            return Optional.empty();
        }
        for (final LegacySlot slot : descriptor.slots()) {
            if (slot.role() == SlotRole.DELEGATE) {
                return readField(resolver, slot.alias(), edit);
            }
        }
        return Optional.empty();
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        return decode(resolver, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION)
                .map(SwingUndoDecoderRegistry.Tier2Decode::detail);
    }

    Optional<SwingUndoDecoderRegistry.Tier2Decode> decode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Class<?> editClass = edit.getClass();
        if (editClass.getClassLoader() != resolver.hostClassLoader()) {
            return Optional.empty();
        }
        final String internalName = editClass.getName().replace('.', '/');
        final LegacyEditDescriptor descriptor = descriptorIndex(resolver).get(internalName);
        if (descriptor == null || descriptor.slots().isEmpty() || !authorized(resolver, descriptor.requiredAliases())) {
            return Optional.empty();
        }
        return Optional.of(decodeDescriptor(resolver, edit, label, context, descriptor));
    }

    private SwingUndoDecoderRegistry.Tier2Decode decodeDescriptor(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context,
            final LegacyEditDescriptor descriptor) {

        final List<String> targetValues = new ArrayList<>();
        final List<String> beforeValues = new ArrayList<>();
        final List<String> afterValues = new ArrayList<>();
        final List<String> auxiliaryValues = new ArrayList<>();
        final List<String> addTargetValues = new ArrayList<>();
        final List<String> involutionValues = new ArrayList<>();
        final Map<Integer, Object> rawSlotsByOrder = new HashMap<>();

        int declaredTarget = 0;
        int declaredBefore = 0;
        int declaredAfter = 0;
        int declaredAddFlag = 0;
        int declaredAddOnlyFlag = 0;
        int declaredAddTarget = 0;
        int declaredResetFalse = 0;
        int declaredInvolution = 0;
        Optional<Object> firstRawTarget = Optional.empty();
        Optional<Boolean> addFlagValue = Optional.empty();
        Optional<Boolean> addOnlyFlagValue = Optional.empty();
        Optional<String> resetFalseBefore = Optional.empty();
        boolean sawOpaqueValue = false;
        boolean sawNonNullReference = false;
        boolean sawNullAfterSlot = false;

        for (final LegacySlot slot : descriptor.slots()) {
            final Optional<Object> raw = readField(resolver, slot.alias(), edit);
            raw.ifPresent(value -> rawSlotsByOrder.put(slot.order(), value));
            switch (slot.role()) {
                case TARGET -> {
                    declaredTarget++;
                    if (raw.isPresent()) {
                        sawNonNullReference = true;
                        if (firstRawTarget.isEmpty()) {
                            firstRawTarget = raw;
                        }
                        final Optional<String> formatted = formatValue(resolver, raw.orElseThrow());
                        if (formatted.isPresent()) {
                            targetValues.add(formatted.orElseThrow());
                        } else {
                            sawOpaqueValue = true;
                        }
                    }
                }
                case BEFORE -> {
                    declaredBefore++;
                    if (raw.isPresent()) {
                        final Optional<String> formatted = formatValue(resolver, raw.orElseThrow());
                        if (formatted.isPresent()) {
                            beforeValues.add(formatted.orElseThrow());
                        } else {
                            sawOpaqueValue = true;
                        }
                    }
                }
                case AFTER -> {
                    declaredAfter++;
                    if (raw.isPresent()) {
                        final Optional<String> formatted = formatValue(resolver, raw.orElseThrow());
                        if (formatted.isPresent()) {
                            afterValues.add(formatted.orElseThrow());
                        } else {
                            sawOpaqueValue = true;
                        }
                    } else {
                        sawNullAfterSlot = true;
                    }
                }
                case COUNT, FLAG -> {
                    if (raw.isPresent()) {
                        final Optional<String> formatted = formatValue(resolver, raw.orElseThrow());
                        if (formatted.isPresent()) {
                            auxiliaryValues.add(formatted.orElseThrow());
                        } else {
                            sawOpaqueValue = true;
                        }
                    }
                }
                case ADD_FLAG -> {
                    declaredAddFlag++;
                    if (raw.isPresent() && raw.orElseThrow() instanceof Boolean flag) {
                        addFlagValue = Optional.of(flag);
                    } else if (raw.isPresent()) {
                        sawOpaqueValue = true;
                    }
                }
                case ADD_ONLY_FLAG -> {
                    declaredAddOnlyFlag++;
                    if (raw.isPresent() && raw.orElseThrow() instanceof Boolean flag) {
                        addOnlyFlagValue = Optional.of(flag);
                    } else if (raw.isPresent()) {
                        sawOpaqueValue = true;
                    }
                }
                case ADD_TARGET -> {
                    declaredAddTarget++;
                    if (raw.isPresent()) {
                        sawNonNullReference = true;
                        final Optional<String> formatted = formatValue(resolver, raw.orElseThrow());
                        if (formatted.isPresent()) {
                            targetValues.add(formatted.orElseThrow());
                            addTargetValues.add(formatted.orElseThrow());
                        } else {
                            sawOpaqueValue = true;
                        }
                    }
                }
                case RESET_FALSE -> {
                    declaredResetFalse++;
                    if (raw.isPresent() && raw.orElseThrow() instanceof Boolean flag) {
                        resetFalseBefore = Optional.of(HistoryVocabulary.encodeBoolean(flag));
                    } else if (raw.isPresent()) {
                        sawOpaqueValue = true;
                    }
                }
                case INVOLUTION -> {
                    declaredInvolution++;
                    if (raw.isPresent()) {
                        sawNonNullReference = true;
                        final Optional<String> formatted = formatValue(resolver, raw.orElseThrow());
                        if (formatted.isPresent()) {
                            involutionValues.add(formatted.orElseThrow());
                        } else {
                            sawOpaqueValue = true;
                        }
                    }
                }
                case DELEGATE, OPAQUE -> {
                    if (raw.isPresent()) {
                        sawNonNullReference = true;
                        sawOpaqueValue = true;
                    }
                }
            }
        }

        final boolean lazyRefSlug = LAZY_REF_SLUGS.contains(descriptor.slug());
        if (lazyRefSlug
                && sawNullAfterSlot
                && afterValues.isEmpty()
                && context == SwingUndoDecodeContext.ADD_EDIT_TIP) {
            if (SLUG_POINT_SHAPE_FILL_EDIT.equals(descriptor.slug()) && declaredAfter == 2) {
                for (final Object liveValue : resolvePointShapeFillLiveAfter(resolver, firstRawTarget)) {
                    final Optional<String> formatted = formatValue(resolver, liveValue);
                    if (formatted.isPresent()) {
                        afterValues.add(formatted.orElseThrow());
                    } else {
                        sawOpaqueValue = true;
                    }
                }
            } else if (declaredAfter == 1) {
                final Optional<Object> liveAfter =
                        resolveLiveAfter(resolver, descriptor.slug(), firstRawTarget, rawSlotsByOrder);
                if (liveAfter.isPresent()) {
                    final Optional<String> formatted = formatValue(resolver, liveAfter.orElseThrow());
                    if (formatted.isPresent()) {
                        afterValues.add(formatted.orElseThrow());
                    } else {
                        sawOpaqueValue = true;
                    }
                }
            }
        }

        final Optional<String> targetId = !targetValues.isEmpty() ? Optional.of(targetValues.get(0)) : Optional.empty();
        final Optional<String> targetDisplayName =
                targetValues.size() > 1 ? Optional.of(targetValues.get(1)) : Optional.empty();
        final HistoryTarget target = new HistoryTarget("LEGACY_UI_EDIT", targetId, targetDisplayName);

        final boolean hasBeforeAfterRoles = declaredBefore > 0 && declaredAfter > 0;
        final Optional<String> beforeText = declaredBefore > 0 && beforeValues.size() == declaredBefore
                ? Optional.of(joinValues(beforeValues))
                : Optional.empty();
        final Optional<String> afterText = declaredAfter > 0 && afterValues.size() == declaredAfter
                ? Optional.of(joinValues(afterValues))
                : Optional.empty();

        if (hasBeforeAfterRoles && beforeText.isPresent() && afterText.isPresent()) {
            return SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(0, "legacyUiState", beforeText.orElseThrow(), afterText.orElseThrow())),
                    Optional.empty(),
                    Optional.empty()));
        }

        final Optional<String> auxSummary =
                !auxiliaryValues.isEmpty() ? Optional.of(joinValues(auxiliaryValues)) : Optional.empty();

        if (declaredAddFlag > 0
                && addFlagValue.isPresent()
                && declaredTarget > 0
                && targetValues.size() == declaredTarget
                && !sawOpaqueValue) {
            final HistoryChange.Operation operation =
                    addFlagValue.orElseThrow() ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE;
            final Optional<String> changeBefore =
                    operation == HistoryChange.Operation.REMOVE ? auxSummary : Optional.empty();
            final Optional<String> changeAfter =
                    operation == HistoryChange.Operation.ADD ? auxSummary : Optional.empty();
            return SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            operation,
                            Optional.of(0),
                            Optional.of("legacyUiState"),
                            changeBefore,
                            changeAfter,
                            OBJECT_CONTEXT)),
                    Optional.empty(),
                    Optional.empty()));
        }

        if (declaredAddOnlyFlag > 0
                && addOnlyFlagValue.filter(Boolean::booleanValue).isPresent()
                && declaredTarget > 0
                && targetValues.size() == declaredTarget
                && !sawOpaqueValue) {
            return SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.ADD,
                            Optional.of(0),
                            Optional.of("legacyUiState"),
                            Optional.empty(),
                            auxSummary,
                            OBJECT_CONTEXT)),
                    Optional.empty(),
                    Optional.empty()));
        }

        if (declaredAddTarget > 0 && addTargetValues.size() == declaredAddTarget && !sawOpaqueValue) {
            return SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.ADD,
                            Optional.of(0),
                            Optional.of("legacyUiState"),
                            Optional.empty(),
                            auxSummary,
                            OBJECT_CONTEXT)),
                    Optional.empty(),
                    Optional.empty()));
        }

        if (declaredResetFalse > 0 && resetFalseBefore.isPresent() && sawNonNullReference) {
            return SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(
                            0,
                            "legacyUiState",
                            resetFalseBefore.orElseThrow(),
                            HistoryVocabulary.encodeBoolean(false))),
                    Optional.empty(),
                    Optional.empty()));
        }

        if (declaredInvolution > 0
                && involutionValues.size() == declaredInvolution
                && !targetValues.isEmpty()
                && !sawOpaqueValue) {
            final String countText = joinValues(involutionValues);
            return SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(
                            0, "legacyUiState", countText, HistoryVocabulary.encodeValueToken("REVERSED", countText))),
                    Optional.empty(),
                    Optional.empty()));
        }

        final Optional<String> partialBefore =
                hasBeforeAfterRoles ? beforeText : (beforeText.isPresent() ? beforeText : resetFalseBefore);
        final Optional<String> partialAfter = hasBeforeAfterRoles
                ? afterText
                : afterText
                        .or(() -> auxSummary)
                        .or(() -> !involutionValues.isEmpty()
                                ? Optional.of(joinValues(involutionValues))
                                : Optional.empty());

        final String diagnosticCode;
        if (sawOpaqueValue) {
            diagnosticCode = DIAGNOSTIC_OPAQUE_VALUE;
        } else if (hasBeforeAfterRoles && afterText.isPresent() && beforeText.isEmpty()) {
            diagnosticCode = DIAGNOSTIC_BEFORE_UNAVAILABLE;
        } else {
            diagnosticCode = DIAGNOSTIC_FIELDS_UNAVAILABLE;
        }

        final boolean lazyPending =
                lazyRefSlug && hasBeforeAfterRoles && (beforeText.isPresent() ^ afterText.isPresent());
        return new SwingUndoDecoderRegistry.Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("legacyUiState"),
                                partialBefore,
                                partialAfter,
                                OBJECT_CONTEXT)),
                        Optional.empty(),
                        Optional.of(diagnosticCode)),
                lazyPending);
    }

    private static List<Object> resolvePointShapeFillLiveAfter(
            final VerifiedMemberResolver resolver, final Optional<Object> firstRawTarget) {
        if (!authorized(resolver, POINT_SHAPE_FILL_LIVE_ALIASES) || firstRawTarget.isEmpty()) {
            return List.of();
        }
        final Object target = firstRawTarget.orElseThrow();
        final Optional<Object> livePaint =
                invoke(resolver, EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_PAINT_ALIAS, target);
        final Optional<Object> liveStrokeColor = invoke(
                resolver, EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_STROKE_COLOR_ALIAS, target);
        if (livePaint.isEmpty() && liveStrokeColor.isEmpty()) {
            return List.of();
        }
        final List<Object> liveValues = new ArrayList<>(2);
        livePaint.ifPresent(liveValues::add);
        liveStrokeColor.ifPresent(liveValues::add);
        return liveValues;
    }

    private static Optional<Object> resolveLiveAfter(
            final VerifiedMemberResolver resolver,
            final String slug,
            final Optional<Object> firstRawTarget,
            final Map<Integer, Object> rawSlotsByOrder) {
        if (DIRECT_TARGET_LAZY_SLUGS.contains(slug)) {
            return firstRawTarget;
        }
        if (SLUG_COLOR_PARAM_EDIT.equals(slug)) {
            if (!authorized(resolver, COLOR_PARAM_LIVE_ALIASES) || firstRawTarget.isEmpty()) {
                return Optional.empty();
            }
            final Object paramId = firstRawTarget.orElseThrow();
            return readStaticField(resolver, EditorSwingHistorySliceLoader.LEGACY_UI_APP_REGISTRY_ALIAS)
                    .flatMap(registry -> invoke(
                            resolver, EditorSwingHistorySliceLoader.LEGACY_UI_REGISTRY_LOOKUP_ALIAS, registry, paramId))
                    .flatMap(colorParam -> invoke(
                            resolver,
                            EditorSwingHistorySliceLoader.LEGACY_UI_COLOR_PARAM_GET_COLOR_ALIAS,
                            colorParam,
                            (Object) null));
        }
        if (SLUG_TEXTURE_IMAGE_EDIT.equals(slug)) {
            if (!authorized(resolver, TEXTURE_IMAGE_LIVE_ALIASES)) {
                return Optional.empty();
            }
            final Object textureEditor = rawSlotsByOrder.get(6);
            final Object rawIndex = rawSlotsByOrder.get(5);
            if (textureEditor == null || !(rawIndex instanceof Integer pageIndex) || pageIndex < 0) {
                return Optional.empty();
            }
            return readField(
                            resolver,
                            EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_EDITOR_CONTROLLER_ALIAS,
                            textureEditor)
                    .flatMap(controller -> readField(
                            resolver,
                            EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_CONTROLLER_MANAGER_ALIAS,
                            controller))
                    .flatMap(manager -> invoke(
                            resolver, EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_MANAGER_PAGES_ALIAS, manager))
                    .flatMap(pages -> readIndexedArrayElement(pages, pageIndex))
                    .flatMap(page ->
                            invoke(resolver, EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_PAGE_IMAGE_ALIAS, page))
                    .flatMap(ldImage -> invoke(
                            resolver, EditorSwingHistorySliceLoader.LEGACY_UI_LD_IMAGE_BUFFERED_IMAGE_ALIAS, ldImage));
        }
        return Optional.empty();
    }

    private static Optional<Object> readIndexedArrayElement(final Object arrayObj, final int index) {
        if (arrayObj == null || !arrayObj.getClass().isArray() || index < 0) {
            return Optional.empty();
        }
        final int length = Array.getLength(arrayObj);
        if (index >= length) {
            return Optional.empty();
        }
        return Optional.ofNullable(Array.get(arrayObj, index));
    }

    private static Map<String, LegacyEditDescriptor> descriptorIndex(final VerifiedMemberResolver resolver) {
        synchronized (CACHE) {
            final Map<String, LegacyEditDescriptor> cached = CACHE.get(resolver);
            if (cached != null) {
                return cached;
            }
        }
        final Map<String, String> classAliasByOwner = new HashMap<>();
        final Map<String, String> slugByOwner = new HashMap<>();
        final Map<String, List<LegacySlot>> slotsByOwner = new HashMap<>();

        for (final StaticSelector selector : resolver.verifiedSelectors()) {
            final String alias = selector.alias();
            if (!alias.startsWith(LEGACY_UI_PREFIX)) {
                continue;
            }
            if (selector.kind() == StaticSelector.Kind.CLASS && alias.endsWith(CLASS_SUFFIX)) {
                final String slug = alias.substring(LEGACY_UI_PREFIX.length(), alias.length() - CLASS_SUFFIX.length());
                classAliasByOwner.put(selector.ownerInternalName(), alias);
                slugByOwner.put(selector.ownerInternalName(), slug);
            } else if (selector.kind() == StaticSelector.Kind.FIELD && alias.contains(FIELD_MARKER)) {
                slotsByOwner
                        .computeIfAbsent(selector.ownerInternalName(), ignored -> new ArrayList<>())
                        .add(parseSlot(alias));
            }
        }

        final Map<String, LegacyEditDescriptor> built = new HashMap<>();
        for (final Map.Entry<String, String> entry : classAliasByOwner.entrySet()) {
            final String owner = entry.getKey();
            final List<LegacySlot> slots = slotsByOwner.getOrDefault(owner, List.of());
            slots.sort(Comparator.comparingInt(LegacySlot::order));
            final List<LegacySlot> immutableSlots = List.copyOf(slots);
            final Set<String> required = new LinkedHashSet<>(immutableSlots.size() + 1);
            required.add(entry.getValue());
            for (final LegacySlot slot : immutableSlots) {
                required.add(slot.alias());
            }
            built.put(
                    owner,
                    new LegacyEditDescriptor(
                            entry.getValue(), slugByOwner.get(owner), immutableSlots, Set.copyOf(required)));
        }
        final Map<String, LegacyEditDescriptor> immutable = Map.copyOf(built);
        synchronized (CACHE) {
            CACHE.put(resolver, immutable);
        }
        return immutable;
    }

    private static LegacySlot parseSlot(final String alias) {
        final int idx = alias.lastIndexOf(FIELD_MARKER);
        if (idx < 0) {
            return new LegacySlot(Integer.MAX_VALUE, alias, SlotRole.OPAQUE);
        }
        final String tail = alias.substring(idx + FIELD_MARKER.length());
        final int dot = tail.indexOf('.');
        final String orderText = dot >= 0 ? tail.substring(0, dot) : tail;
        final String roleText = dot >= 0 ? tail.substring(dot + 1) : "";
        int order;
        try {
            order = Integer.parseInt(orderText);
        } catch (NumberFormatException ignored) {
            order = Integer.MAX_VALUE;
        }
        return new LegacySlot(order, alias, SlotRole.fromToken(roleText));
    }

    private static String joinValues(final List<String> values) {
        if (values.size() == 1) {
            return values.get(0);
        }
        return HistoryVocabulary.encodeValueToken("SUMMARY_LIST", values);
    }
}
