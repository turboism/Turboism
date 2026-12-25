package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatScalar;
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
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Data-driven read-only Tier-2 decoder covering all 41 legacy-ui Swing {@code UndoableEdit}
 * classes using only verified class and field selectors from {@code editor-swing-history.json}.
 *
 * <p>Zero host class or field symbols are hardcoded here: the class-to-field-aliases table is
 * derived dynamically from {@link VerifiedMemberResolver#verifiedSelectors()} and authorized per
 * edit class before reading.</p>
 */
final class SwingLegacyUiUndoDecoder {

    private static final String LEGACY_UI_PREFIX = EditorSwingHistorySliceLoader.DOMAIN_ALIAS_PREFIX + "legacy-ui.";
    private static final String CLASS_SUFFIX = ".class";
    private static final String FIELD_MARKER = ".slot-";

    private static final Map<VerifiedMemberResolver, Map<String, LegacyEditDescriptor>> CACHE = new WeakHashMap<>();

    private record LegacyEditDescriptor(
            String classAlias, String slug, List<String> fieldAliases, Set<String> requiredAliases) {}

    static Set<String> declaredTargetTypes() {
        return Set.of("LEGACY_UI_EDIT");
    }

    static Set<String> declaredProperties() {
        return Set.of("legacyUiState");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of("history.swing.legacy-ui.before-unavailable", "history.swing.legacy-ui.fields-unavailable");
    }

    void registerExactRoutes(
            final VerifiedMemberResolver resolver, final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        for (final LegacyEditDescriptor descriptor : descriptorIndex(resolver).values()) {
            if (!descriptor.fieldAliases().isEmpty()) {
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
        if (descriptor == null
                || descriptor.fieldAliases().isEmpty()
                || !authorized(resolver, descriptor.requiredAliases())) {
            return Optional.empty();
        }
        return Optional.of(decodeDescriptor(resolver, edit, label, descriptor));
    }

    private HistoryEntryDetail decodeDescriptor(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final LegacyEditDescriptor descriptor) {

        final List<Optional<Object>> values =
                new ArrayList<>(descriptor.fieldAliases().size());
        for (final String fieldAlias : descriptor.fieldAliases()) {
            values.add(readField(resolver, fieldAlias, edit));
        }

        final Optional<String> targetId = values.get(0)
                .flatMap(SwingLegacyUiUndoDecoder::formatValue)
                .or(() -> optionalText(descriptor.slug(), MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("LEGACY_UI_EDIT", targetId, Optional.empty());

        final List<HistoryChange> fullChanges = new ArrayList<>();
        if (values.size() >= 3) {
            final Optional<String> before = values.get(1).flatMap(SwingLegacyUiUndoDecoder::formatValue);
            final Optional<String> after = values.get(2).flatMap(SwingLegacyUiUndoDecoder::formatValue);
            if (before.isPresent() && after.isPresent()) {
                fullChanges.add(HistoryChange.set(0, "legacyUiState", before.orElseThrow(), after.orElseThrow()));
            }
        }
        if (!fullChanges.isEmpty()) {
            return new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.copyOf(fullChanges),
                    Optional.empty(),
                    Optional.empty());
        }

        final List<HistoryChange> partialChanges = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            final Optional<String> formatted = values.get(i).flatMap(SwingLegacyUiUndoDecoder::formatValue);
            if (formatted.isPresent()) {
                partialChanges.add(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("legacyUiState"),
                        Optional.empty(),
                        formatted,
                        OBJECT_CONTEXT));
                break;
            }
        }
        if (!partialChanges.isEmpty()) {
            return new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.copyOf(partialChanges),
                    Optional.empty(),
                    Optional.of("history.swing.legacy-ui.before-unavailable"));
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
                        Optional.empty(),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of("history.swing.legacy-ui.fields-unavailable"));
    }

    private static Optional<String> formatValue(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value.getClass().isArray()) {
            return Optional.of("array[" + Array.getLength(value) + "]");
        }
        if (value instanceof Collection<?> collection) {
            return Optional.of("collection[" + collection.size() + "]");
        }
        if (value instanceof Map<?, ?> map) {
            return Optional.of("map[" + map.size() + "]");
        }
        return formatScalar(value);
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
        final Map<String, List<String>> fieldAliasesByOwner = new HashMap<>();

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
                fieldAliasesByOwner
                        .computeIfAbsent(selector.ownerInternalName(), ignored -> new ArrayList<>())
                        .add(alias);
            }
        }

        final Map<String, LegacyEditDescriptor> built = new HashMap<>();
        for (final Map.Entry<String, String> entry : classAliasByOwner.entrySet()) {
            final String owner = entry.getKey();
            final List<String> fields = fieldAliasesByOwner.getOrDefault(owner, List.of());
            fields.sort(Comparator.comparingInt(SwingLegacyUiUndoDecoder::fieldOrder));
            final List<String> immutableFields = List.copyOf(fields);
            final Set<String> required = new LinkedHashSet<>(immutableFields.size() + 1);
            required.add(entry.getValue());
            required.addAll(immutableFields);
            built.put(
                    owner,
                    new LegacyEditDescriptor(
                            entry.getValue(), slugByOwner.get(owner), immutableFields, Set.copyOf(required)));
        }
        final Map<String, LegacyEditDescriptor> immutable = Map.copyOf(built);
        synchronized (CACHE) {
            CACHE.put(resolver, immutable);
        }
        return immutable;
    }

    private static int fieldOrder(final String alias) {
        final int idx = alias.lastIndexOf(FIELD_MARKER);
        if (idx < 0) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(alias.substring(idx + FIELD_MARKER.length()));
        } catch (NumberFormatException ignored) {
            return Integer.MAX_VALUE;
        }
    }
}
