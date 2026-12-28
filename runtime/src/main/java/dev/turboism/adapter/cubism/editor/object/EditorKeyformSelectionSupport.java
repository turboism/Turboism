package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Color;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Shared stateless keyform grid selection, default-form resolution, native form lookup, color
 * writing, and write-authorization helpers for editor keyform access classes.
 */
public final class EditorKeyformSelectionSupport {

    /**
     * Coordinate view for a keyform parameter axis.
     *
     * @param parameterGuid parameter guid
     * @param value value
     */
    public record CoordinateView(String parameterGuid, float value) {}

    /**
     * Axis view for a keyform parameter.
     *
     * @param parameterGuid parameter guid
     * @param defaultValue default value
     * @param keys keys
     */
    public record AxisView(String parameterGuid, float defaultValue, List<Float> keys) {}

    /**
     * Cell view for a keyform form and coordinates.
     *
     * @param formGuid form guid
     * @param coordinates coordinates
     */
    public record CellView(String formGuid, List<CoordinateView> coordinates) {}

    /**
     * Resolved keyform selection on the active editor adapter.
     *
     * @param coordinates coordinates
     * @param formGuid form guid
     * @param defaultFormGuid default form guid
     */
    public record Selection(List<CoordinateView> coordinates, String formGuid, Optional<String> defaultFormGuid) {}

    private EditorKeyformSelectionSupport() {}

    /**
     * Performs coordinate views on the active editor adapter.
     *
     * @param coordinates coordinates
     * @param parameterGuid parameter guid
     * @param value value
     * @return coordinate views result
     * @param <T> the element or value type
     */
    public static <T> List<CoordinateView> coordinateViews(
            final List<T> coordinates, final Function<T, String> parameterGuid, final Function<T, Float> value) {
        return coordinates.stream()
                .map(c -> new CoordinateView(parameterGuid.apply(c), value.apply(c)))
                .toList();
    }

    /**
     * Performs to coordinates on the active editor adapter.
     *
     * @param coordinates coordinates
     * @param factory factory
     * @return to coordinates result
     * @param <T> the element or value type
     */
    public static <T> List<T> toCoordinates(
            final List<CoordinateView> coordinates, final BiFunction<String, Float, T> factory) {
        return coordinates.stream()
                .map(c -> factory.apply(c.parameterGuid(), c.value()))
                .toList();
    }

    /**
     * Performs tuple on the active editor adapter.
     *
     * @param coordinates coordinates
     * @param duplicateDimensionMessage duplicate dimension message
     * @return tuple result
     */
    public static Map<String, Float> tuple(
            final List<CoordinateView> coordinates, final String duplicateDimensionMessage) {
        final Map<String, Float> result = new HashMap<>();
        for (final CoordinateView coordinate : List.copyOf(coordinates)) {
            if (result.put(coordinate.parameterGuid(), coordinate.value()) != null) {
                throw new IllegalArgumentException(duplicateDimensionMessage);
            }
        }
        return Map.copyOf(result);
    }

    /**
     * Performs select on the active editor adapter.
     *
     * @param axes axes
     * @param cells cells
     * @param morphFormGuids morph form guids
     * @param requested requested
     * @param objectLabel object label
     * @param rejectEmptyAxes reject empty axes
     * @return select result
     */
    public static Selection select(
            final List<AxisView> axes,
            final List<CellView> cells,
            final Set<String> morphFormGuids,
            final List<CoordinateView> requested,
            final String objectLabel,
            final boolean rejectEmptyAxes) {
        if (rejectEmptyAxes && axes.isEmpty()) {
            throw new IllegalArgumentException(objectLabel + " has no ordinary parameter bindings");
        }
        final Map<String, Float> requestedTuple = tuple(requested, "duplicate ordinary coordinate dimension");
        if (requestedTuple.size() != axes.size()) {
            throw new IllegalArgumentException("ordinary " + objectLabel + " keyform requires every bound dimension");
        }
        for (final AxisView axis : axes) {
            if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                throw new IllegalArgumentException("ambiguous declared keys");
            }
            final Float key = requestedTuple.get(axis.parameterGuid());
            if (key == null || !axis.keys().contains(key)) {
                throw new IllegalArgumentException("ordinary coordinate is not a declared key");
            }
        }
        final Map<Map<String, Float>, CellView> cellsByTuple = new HashMap<>();
        final Map<String, Integer> references = new HashMap<>();
        for (final CellView cell : cells) {
            if (cellsByTuple.put(tuple(cell.coordinates(), "duplicate ordinary coordinate dimension"), cell) != null) {
                throw new IllegalArgumentException("duplicate ordinary keyform tuple");
            }
            references.merge(cell.formGuid(), 1, Integer::sum);
        }
        for (final String morphGuid : morphFormGuids) {
            references.merge(morphGuid, 1, Integer::sum);
        }
        final CellView target = cellsByTuple.get(requestedTuple);
        if (target == null) {
            throw new NoSuchElementException("ordinary " + objectLabel + " keyform cell is missing");
        }
        if (references.get(target.formGuid()) != 1) {
            throw new IllegalArgumentException(
                    morphFormGuids.isEmpty()
                            ? "ordinary " + objectLabel + " keyform aliases another cell"
                            : "ordinary " + objectLabel + " keyform aliases another cell or morph target");
        }
        final List<CoordinateView> normalized = requested.stream()
                .sorted(Comparator.comparing(CoordinateView::parameterGuid))
                .toList();
        return new Selection(
                normalized, target.formGuid(), optionalDefaultFormGuid(axes, cellsByTuple, rejectEmptyAxes));
    }

    /**
     * Performs optional default form guid on the active editor adapter.
     *
     * @param axes axes
     * @param cells cells
     * @param rejectEmptyAxes reject empty axes
     * @return optional default form guid result
     */
    public static Optional<String> optionalDefaultFormGuid(
            final List<AxisView> axes, final List<CellView> cells, final boolean rejectEmptyAxes) {
        if (rejectEmptyAxes && axes.isEmpty()) {
            return Optional.empty();
        }
        final Map<Map<String, Float>, CellView> cellsByTuple = new HashMap<>();
        for (final CellView cell : cells) {
            if (cellsByTuple.put(tuple(cell.coordinates(), "duplicate ordinary coordinate dimension"), cell) != null) {
                throw new IllegalArgumentException("duplicate ordinary keyform tuple");
            }
        }
        return optionalDefaultFormGuid(axes, cellsByTuple, rejectEmptyAxes);
    }

    /**
     * Performs optional default form guid on the active editor adapter.
     *
     * @param axes axes
     * @param cellsByTuple cells by tuple
     * @param rejectEmptyAxes reject empty axes
     * @return optional default form guid result
     */
    public static Optional<String> optionalDefaultFormGuid(
            final List<AxisView> axes,
            final Map<Map<String, Float>, CellView> cellsByTuple,
            final boolean rejectEmptyAxes) {
        if (rejectEmptyAxes && axes.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, Float> defaults = new HashMap<>();
        for (final AxisView axis : axes) {
            if (!axis.keys().contains(axis.defaultValue())) {
                return Optional.empty();
            }
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        final CellView base = cellsByTuple.get(defaults);
        return base == null ? Optional.empty() : Optional.of(base.formGuid());
    }

    /**
     * Performs is default form on the active editor adapter.
     *
     * @param defaultFormGuid default form guid
     * @param formGuid form guid
     * @return is default form result
     */
    public static boolean isDefaultForm(final Optional<String> defaultFormGuid, final String formGuid) {
        return defaultFormGuid.map(formGuid::equals).orElse(false);
    }

    /**
     * Performs require not default form on the active editor adapter.
     *
     * @param defaultFormGuid default form guid
     * @param formGuid form guid
     * @param message message
     */
    public static void requireNotDefaultForm(
            final Optional<String> defaultFormGuid, final String formGuid, final String message) {
        if (isDefaultForm(defaultFormGuid, formGuid)) {
            throw new UnsupportedOperationException(message);
        }
    }

    /**
     * Performs native form on the active editor adapter.
     *
     * @param resolver resolver
     * @param source source
     * @param keyformsAlias keyforms alias
     * @param formGuid form guid
     * @param stale stale
     * @return native form result
     */
    public static Object nativeForm(
            final VerifiedMemberResolver resolver,
            final Object source,
            final String keyformsAlias,
            final String formGuid,
            final Supplier<IllegalStateException> stale) {
        return EditorObjectCallSites.withHandles(resolver, handles -> {
            final Object raw = handles.invoke(keyformsAlias, source);
            if (!(raw instanceof List<?> forms)) {
                throw stale.get();
            }
            Object found = null;
            for (final Object candidate : forms) {
                final Object nativeGuid = handles.invoke("cubism.editor-history.semantic.form.guid", candidate);
                final Object value = handles.invoke("cubism.editor-model.form-guid.value", nativeGuid);
                if (formGuid.equals(value)) {
                    if (found != null) {
                        throw stale.get();
                    }
                    found = candidate;
                }
            }
            if (found == null) {
                throw stale.get();
            }
            return found;
        });
    }

    /**
     * Performs native forms on the active editor adapter.
     *
     * @param resolver resolver
     * @param currentSource current source
     * @param source source
     * @param keyformsAlias keyforms alias
     * @param filterByGrid filter by grid
     * @param stale stale
     * @return native forms result
     */
    public static Map<String, Object> nativeForms(
            final VerifiedMemberResolver resolver,
            final Supplier<Object> currentSource,
            final Object source,
            final String keyformsAlias,
            final boolean filterByGrid,
            final Supplier<IllegalStateException> stale) {
        if (currentSource.get() != source) {
            throw stale.get();
        }
        return nativeForms(resolver, source, keyformsAlias, filterByGrid, stale);
    }

    /**
     * Performs native forms on the active editor adapter.
     *
     * @param resolver resolver
     * @param source source
     * @param keyformsAlias keyforms alias
     * @param filterByGrid filter by grid
     * @param stale stale
     * @return native forms result
     */
    public static Map<String, Object> nativeForms(
            final VerifiedMemberResolver resolver,
            final Object source,
            final String keyformsAlias,
            final boolean filterByGrid,
            final Supplier<IllegalStateException> stale) {
        return EditorObjectCallSites.withHandles(resolver, handles -> {
            final Object grid = filterByGrid
                    ? handles.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source)
                    : null;
            final Object raw = handles.invoke(keyformsAlias, source);
            if (!(raw instanceof List<?> forms)) {
                throw stale.get();
            }
            final var result = new HashMap<String, Object>();
            for (final Object candidate : forms) {
                final Object nativeGuid = handles.invoke("cubism.editor-history.semantic.form.guid", candidate);
                if (filterByGrid) {
                    final Object gridRows = handles.invoke(
                            "cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid);
                    if (!(gridRows instanceof List<?> rows) || rows.isEmpty()) {
                        continue;
                    }
                }
                final Object value = handles.invoke("cubism.editor-model.form-guid.value", nativeGuid);
                if (!(value instanceof String text) || result.putIfAbsent(text, candidate) != null) {
                    throw stale.get();
                }
            }
            return result;
        });
    }

    /**
     * Performs require form identities on the active editor adapter.
     *
     * @param resolver resolver
     * @param currentSource current source
     * @param source source
     * @param keyformsAlias keyforms alias
     * @param filterByGrid filter by grid
     * @param expected expected
     * @param stale stale
     */
    public static void requireFormIdentities(
            final VerifiedMemberResolver resolver,
            final Supplier<Object> currentSource,
            final Object source,
            final String keyformsAlias,
            final boolean filterByGrid,
            final Map<String, Object> expected,
            final Supplier<IllegalStateException> stale) {
        final Map<String, Object> current =
                nativeForms(resolver, currentSource, source, keyformsAlias, filterByGrid, stale);
        if (!current.keySet().equals(expected.keySet())
                || expected.entrySet().stream().anyMatch(e -> current.get(e.getKey()) != e.getValue())) {
            throw stale.get();
        }
    }

    /**
     * Performs require write authorized on the active editor adapter.
     *
     * @param resolver resolver
     * @param adapterSliceId adapter slice id
     * @param capabilityId capability id
     * @param requiredAliases required aliases
     * @param unavailableMessage unavailable message
     */
    public static void requireWriteAuthorized(
            final VerifiedMemberResolver resolver,
            final String adapterSliceId,
            final String capabilityId,
            final Set<String> requiredAliases,
            final String unavailableMessage) {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(adapterSliceId, capabilityId, requiredAliases)) {
            throw new UnsupportedOperationException(unavailableMessage);
        }
    }

    /**
     * Performs require unit color on the active editor adapter.
     *
     * @param color color
     * @param name name
     * @return require unit color result
     */
    public static Color requireUnitColor(final Color color, final String name) {
        Objects.requireNonNull(color, name);
        if (!(color.red() >= 0.0f && color.red() <= 1.0f)
                || !(color.green() >= 0.0f && color.green() <= 1.0f)
                || !(color.blue() >= 0.0f && color.blue() <= 1.0f)
                || !(color.alpha() >= 0.0f && color.alpha() <= 1.0f)) {
            throw new IllegalArgumentException(name + " channels outside 0..1");
        }
        return color;
    }

    /**
     * Performs set native color on the active editor adapter.
     *
     * @param resolver resolver
     * @param colorAlias color alias
     * @param target target
     * @param color color
     * @param nullColorMessage null color message
     */
    public static void setNativeColor(
            final VerifiedMemberResolver resolver,
            final String colorAlias,
            final Object target,
            final Color color,
            final String nullColorMessage) {
        EditorObjectCallSites.withHandles(resolver, handles -> {
            final Object nativeColor = handles.invoke(colorAlias, target);
            if (nativeColor == null) {
                throw new IllegalStateException(nullColorMessage);
            }
            handles.invoke("cubism.editor-model.float-color.set-red", nativeColor, Float.valueOf(color.red()));
            handles.invoke("cubism.editor-model.float-color.set-green", nativeColor, Float.valueOf(color.green()));
            handles.invoke("cubism.editor-model.float-color.set-blue", nativeColor, Float.valueOf(color.blue()));
            handles.invoke("cubism.editor-model.float-color.set-alpha", nativeColor, Float.valueOf(color.alpha()));
            return null;
        });
    }
}
