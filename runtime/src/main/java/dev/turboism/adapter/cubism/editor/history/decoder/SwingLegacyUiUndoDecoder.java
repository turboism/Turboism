package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatValue;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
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

    private static final Map<VerifiedMemberResolver, Map<String, LegacyEditDescriptor>> CACHE = new WeakHashMap<>();

    enum SlotRole {
        TARGET,
        BEFORE,
        AFTER,
        COUNT,
        FLAG,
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
            if (!descriptor.slots().isEmpty()) {
                registrar.register(
                        descriptor.classAlias(),
                        descriptor.requiredAliases(),
                        (r, edit, label) -> Optional.of(decodeDescriptor(r, edit, label, descriptor)));
            }
        }
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Class<?> editClass = edit.getClass();
        if (editClass.getClassLoader() != resolver.hostClassLoader()) {
            return Optional.empty();
        }
        final String internalName = editClass.getName().replace('.', '/');
        final LegacyEditDescriptor descriptor = descriptorIndex(resolver).get(internalName);
        if (descriptor == null || descriptor.slots().isEmpty() || !authorized(resolver, descriptor.requiredAliases())) {
            return Optional.empty();
        }
        return Optional.of(decodeDescriptor(resolver, edit, label, descriptor));
    }

    private HistoryEntryDetail decodeDescriptor(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final LegacyEditDescriptor descriptor) {

        final List<String> targetValues = new ArrayList<>();
        final List<String> beforeValues = new ArrayList<>();
        final List<String> afterValues = new ArrayList<>();
        final List<String> auxiliaryValues = new ArrayList<>();

        int declaredBefore = 0;
        int declaredAfter = 0;
        boolean sawOpaqueValue = false;
        boolean sawNonNullField = false;

        for (final LegacySlot slot : descriptor.slots()) {
            final Optional<Object> raw = readField(resolver, slot.alias(), edit);
            if (raw.isPresent()) {
                sawNonNullField = true;
            }
            switch (slot.role()) {
                case TARGET -> {
                    if (raw.isPresent()) {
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
                case OPAQUE -> {
                    if (raw.isPresent()) {
                        sawOpaqueValue = true;
                    }
                }
            }
        }

        final Optional<String> targetId = !targetValues.isEmpty()
                ? Optional.of(targetValues.get(0))
                : optionalText(descriptor.slug(), MAX_ID_LENGTH);
        final Optional<String> targetDisplayName =
                targetValues.size() > 1 ? Optional.of(targetValues.get(1)) : Optional.empty();
        final HistoryTarget target = new HistoryTarget("LEGACY_UI_EDIT", targetId, targetDisplayName);

        final boolean hasBeforeAfterRoles = declaredBefore > 0 && declaredAfter > 0;
        final Optional<String> beforeText = declaredBefore > 0 && beforeValues.size() == declaredBefore
                ? Optional.of(String.join(", ", beforeValues))
                : Optional.empty();
        final Optional<String> afterText = declaredAfter > 0 && afterValues.size() == declaredAfter
                ? Optional.of(String.join(", ", afterValues))
                : Optional.empty();

        if (hasBeforeAfterRoles && beforeText.isPresent() && afterText.isPresent()) {
            return new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(0, "legacyUiState", beforeText.orElseThrow(), afterText.orElseThrow())),
                    Optional.empty(),
                    Optional.empty());
        }

        final Optional<String> partialAfter = afterText
                .or(() ->
                        !auxiliaryValues.isEmpty() ? Optional.of(String.join(", ", auxiliaryValues)) : Optional.empty())
                .or(() -> beforeText);

        final String diagnosticCode;
        if (sawOpaqueValue) {
            diagnosticCode = DIAGNOSTIC_OPAQUE_VALUE;
        } else if (hasBeforeAfterRoles && afterText.isPresent() && beforeText.isEmpty()) {
            diagnosticCode = DIAGNOSTIC_BEFORE_UNAVAILABLE;
        } else if (!sawNonNullField) {
            diagnosticCode = DIAGNOSTIC_FIELDS_UNAVAILABLE;
        } else if (hasBeforeAfterRoles) {
            diagnosticCode = DIAGNOSTIC_FIELDS_UNAVAILABLE;
        } else {
            diagnosticCode = DIAGNOSTIC_OPAQUE_VALUE;
        }

        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("legacyUiState"),
                        Optional.empty(),
                        partialAfter,
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of(diagnosticCode));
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
}
