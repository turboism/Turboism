package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

final class AuthoringSnapshotValidation {

    record Messages(
            String blankIdentity,
            String nonFiniteValue,
            String invalidAxisRange,
            String duplicateAxisGuid,
            String duplicateFormGuid,
            String missingFormMessage,
            boolean appendMissingFormGuid,
            String unknownOrDuplicateDimension,
            String undeclaredCoordinateKey,
            String incompleteCell) {

        static final Messages STANDARD = new Messages(
                "identity must not be blank",
                "value must be finite",
                "invalid parameter range",
                "duplicate axis GUID",
                "duplicate form GUID",
                "missing stored form: ",
                true,
                "unknown or duplicate cell dimension",
                "cell coordinate is not a declared key",
                "incomplete cell coordinates");

        static final Messages GLUE = domain("Glue", "duplicate Glue form");
        static final Messages ROTATION = domain("Rotation", "duplicate Rotation form");
        static final Messages WARP = domain("Warp", "duplicate Warp form or wrong grid size");

        private static Messages domain(final String domain, final String duplicateFormGuid) {
            final String invalidCoordinate = "invalid " + domain + " cell coordinate";
            return new Messages(
                    "blank " + domain + " identity",
                    "nonfinite " + domain + " value",
                    "invalid " + domain + " axis range",
                    "duplicate " + domain + " axis GUID",
                    duplicateFormGuid,
                    "missing " + domain + " form",
                    false,
                    invalidCoordinate,
                    invalidCoordinate,
                    "incomplete " + domain + " cell");
        }

        String formatMissingForm(final String formGuid) {
            return appendMissingFormGuid ? missingFormMessage + formGuid : missingFormMessage;
        }
    }

    private AuthoringSnapshotValidation() {}

    static String requireIdentity(final String value) {
        return requireIdentity(value, Messages.STANDARD.blankIdentity());
    }

    static String requireIdentity(final String value, final Messages messages) {
        return requireIdentity(value, messages.blankIdentity());
    }

    static String requireIdentity(final String value, final String blankMessage) {
        if (Objects.requireNonNull(value, "identity").isBlank()) {
            throw new IllegalArgumentException(blankMessage);
        }
        return value;
    }

    static Optional<String> normalizeOptional(final Optional<String> value, final String name) {
        final Optional<String> nonNull = Objects.requireNonNull(value, name);
        if (nonNull.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = nonNull.orElseThrow().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    static void requireFinite(final float value) {
        requireFinite(value, Messages.STANDARD.nonFiniteValue());
    }

    static void requireFinite(final float value, final Messages messages) {
        requireFinite(value, messages.nonFiniteValue());
    }

    static void requireFinite(final float value, final String nonFiniteMessage) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(nonFiniteMessage);
        }
    }

    static void requireForm(final Set<String> formGuids, final String formGuid) {
        requireForm(formGuids, formGuid, Messages.STANDARD);
    }

    static void requireForm(final Set<String> formGuids, final String formGuid, final Messages messages) {
        if (!formGuids.contains(formGuid)) {
            throw new IllegalArgumentException(messages.formatMissingForm(formGuid));
        }
    }

    static List<Float> validateAxis(
            final String parameterGuid,
            final ParameterId parameterId,
            final float minimum,
            final float defaultValue,
            final float maximum,
            final List<Float> keys) {
        return validateAxis(parameterGuid, parameterId, minimum, defaultValue, maximum, keys, Messages.STANDARD);
    }

    static List<Float> validateAxis(
            final String parameterGuid,
            final ParameterId parameterId,
            final float minimum,
            final float defaultValue,
            final float maximum,
            final List<Float> keys,
            final Messages messages) {
        requireIdentity(parameterGuid, messages);
        Objects.requireNonNull(parameterId, "parameterId");
        requireFinite(minimum, messages);
        requireFinite(defaultValue, messages);
        requireFinite(maximum, messages);
        if (minimum > maximum || defaultValue < minimum || defaultValue > maximum) {
            throw new IllegalArgumentException(messages.invalidAxisRange());
        }
        final List<Float> copiedKeys = List.copyOf(Objects.requireNonNull(keys, "keys"));
        for (final Float key : copiedKeys) {
            requireFinite(key, messages);
        }
        return copiedKeys;
    }

    static <A, F, C, K, M> void validateGrid(
            final List<A> axes,
            final Function<A, String> axisGuidExtractor,
            final Function<A, List<Float>> axisKeysExtractor,
            final List<F> forms,
            final Function<F, String> formGuidExtractor,
            final List<C> cells,
            final Function<C, String> cellFormGuidExtractor,
            final Function<C, List<K>> cellCoordinatesExtractor,
            final Function<K, String> coordinateGuidExtractor,
            final Function<K, Float> coordinateValueExtractor,
            final List<M> morphKeys,
            final Function<M, String> morphFormGuidExtractor) {
        validateGrid(
                axes,
                axisGuidExtractor,
                axisKeysExtractor,
                forms,
                formGuidExtractor,
                null,
                cells,
                cellFormGuidExtractor,
                cellCoordinatesExtractor,
                coordinateGuidExtractor,
                coordinateValueExtractor,
                morphKeys,
                morphFormGuidExtractor,
                Messages.STANDARD);
    }

    static <A, F, C, K> void validateGrid(
            final List<A> axes,
            final Function<A, String> axisGuidExtractor,
            final Function<A, List<Float>> axisKeysExtractor,
            final List<F> forms,
            final Function<F, String> formGuidExtractor,
            final Consumer<F> formValidator,
            final List<C> cells,
            final Function<C, String> cellFormGuidExtractor,
            final Function<C, List<K>> cellCoordinatesExtractor,
            final Function<K, String> coordinateGuidExtractor,
            final Function<K, Float> coordinateValueExtractor,
            final Messages messages) {
        validateGrid(
                axes,
                axisGuidExtractor,
                axisKeysExtractor,
                forms,
                formGuidExtractor,
                formValidator,
                cells,
                cellFormGuidExtractor,
                cellCoordinatesExtractor,
                coordinateGuidExtractor,
                coordinateValueExtractor,
                List.of(),
                null,
                messages);
    }

    static <A, F, C, K, M> void validateGrid(
            final List<A> axes,
            final Function<A, String> axisGuidExtractor,
            final Function<A, List<Float>> axisKeysExtractor,
            final List<F> forms,
            final Function<F, String> formGuidExtractor,
            final Consumer<F> formValidator,
            final List<C> cells,
            final Function<C, String> cellFormGuidExtractor,
            final Function<C, List<K>> cellCoordinatesExtractor,
            final Function<K, String> coordinateGuidExtractor,
            final Function<K, Float> coordinateValueExtractor,
            final List<M> morphKeys,
            final Function<M, String> morphFormGuidExtractor,
            final Messages messages) {
        final var axisByGuid = new HashMap<String, A>();
        for (final A axis : axes) {
            if (axisByGuid.putIfAbsent(axisGuidExtractor.apply(axis), axis) != null) {
                throw new IllegalArgumentException(messages.duplicateAxisGuid());
            }
        }
        final var formGuids = new HashSet<String>();
        for (final F form : forms) {
            if (!formGuids.add(formGuidExtractor.apply(form))) {
                throw new IllegalArgumentException(messages.duplicateFormGuid());
            }
            if (formValidator != null) {
                formValidator.accept(form);
            }
        }
        for (final C cell : cells) {
            requireForm(formGuids, cellFormGuidExtractor.apply(cell), messages);
            final var dimensions = new HashSet<String>();
            for (final K coordinate : cellCoordinatesExtractor.apply(cell)) {
                final String parameterGuid = coordinateGuidExtractor.apply(coordinate);
                final A axis = axisByGuid.get(parameterGuid);
                if (axis == null || !dimensions.add(parameterGuid)) {
                    throw new IllegalArgumentException(messages.unknownOrDuplicateDimension());
                }
                if (!axisKeysExtractor.apply(axis).contains(coordinateValueExtractor.apply(coordinate))) {
                    throw new IllegalArgumentException(messages.undeclaredCoordinateKey());
                }
            }
            if (dimensions.size() != axes.size()) {
                throw new IllegalArgumentException(messages.incompleteCell());
            }
        }
        if (morphKeys != null && !morphKeys.isEmpty()) {
            for (final M morphKey : morphKeys) {
                requireForm(formGuids, morphFormGuidExtractor.apply(morphKey), messages);
            }
        }
    }
}
