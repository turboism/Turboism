package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Shared stateless batch grid validation, native form verification, restorable-domain rollback
 * protection, transactional write wrapping, and drawable keyform property write/restore helpers.
 */
public final class EditorKeyformWriteSupport {
    /** Internal adapter constant for multiply color alias. */
    public static final String MULTIPLY_COLOR_ALIAS = "cubism.editor-model.drawable-form.multiply-color";
    /** Internal adapter constant for screen color alias. */
    public static final String SCREEN_COLOR_ALIAS = "cubism.editor-model.drawable-form.screen-color";

    private static final String DRAW_ORDER_SET_ALIAS = "cubism.editor-model.drawable-form.set-draw-order";
    private static final String OPACITY_SET_ALIAS = "cubism.editor-model.drawable-form.set-opacity";
    private static final String NULL_COLOR_MESSAGE = "stored drawable color is null";

    /**
     * Indexed keyform grid for batch writes on the active editor adapter.
     *
     * @param axes axes
     * @param cellsByTuple cells by tuple
     * @param ordinaryCellsByForm ordinary cells by form
     * @param references references
     * @param morphFormGuids morph form guids
     */
    public record BatchGrid(
            List<AxisView> axes,
            Map<Map<String, Float>, CellView> cellsByTuple,
            Map<String, Set<Map<String, Float>>> ordinaryCellsByForm,
            Map<String, Integer> references,
            Set<String> morphFormGuids) {

        /**
         * Performs index on the active editor adapter.
         *
         * @param axes axes
         * @param cells cells
         * @param morphFormGuids morph form guids
         * @return index result
         */
        public static BatchGrid index(
                final List<AxisView> axes, final List<CellView> cells, final Set<String> morphFormGuids) {
            for (final AxisView axis : axes) {
                if (new HashSet<>(axis.keys()).size() != axis.keys().size()) {
                    throw new IllegalArgumentException("ambiguous declared keys");
                }
            }
            final Map<Map<String, Float>, CellView> cellsByTuple = new HashMap<>();
            final Map<String, Set<Map<String, Float>>> ordinaryCellsByForm = new HashMap<>();
            final Map<String, Integer> references = new HashMap<>();
            for (final CellView cell : cells) {
                final Map<String, Float> coords = EditorKeyformSelectionSupport.tuple(
                        cell.coordinates(), "duplicate ordinary coordinate dimension");
                if (cellsByTuple.put(coords, cell) != null) {
                    throw new IllegalArgumentException("duplicate grid tuple");
                }
                ordinaryCellsByForm
                        .computeIfAbsent(cell.formGuid(), ignored -> new HashSet<>())
                        .add(coords);
                references.merge(cell.formGuid(), 1, Integer::sum);
            }
            for (final String morphGuid : morphFormGuids) {
                references.merge(morphGuid, 1, Integer::sum);
            }
            return new BatchGrid(axes, cellsByTuple, ordinaryCellsByForm, references, Set.copyOf(morphFormGuids));
        }

        /**
         * Performs validate target on the active editor adapter.
         *
         * @param requestedCoordinates requested coordinates
         * @param formGuid form guid
         * @param seenTuples seen tuples
         * @return validate target result
         */
        public Map<String, Float> validateTarget(
                final List<CoordinateView> requestedCoordinates,
                final String formGuid,
                final Set<Map<String, Float>> seenTuples) {
            final Map<String, Float> coordinates = EditorKeyformSelectionSupport.tuple(
                    requestedCoordinates, "duplicate ordinary coordinate dimension");
            if (coordinates.size() != axes.size()
                    || axes.stream()
                            .anyMatch(a -> !coordinates.containsKey(a.parameterGuid())
                                    || !a.keys().contains(coordinates.get(a.parameterGuid())))) {
                throw new IllegalArgumentException("batch requires every declared parameter/key");
            }
            if (!seenTuples.add(coordinates)) {
                throw new IllegalArgumentException("duplicate batch coordinate target");
            }
            final CellView cell = cellsByTuple.get(coordinates);
            if (cell == null || !cell.formGuid().equals(formGuid)) {
                throw new IllegalArgumentException("missing or mismatched batch target");
            }
            return coordinates;
        }

        /**
         * Performs require unique form on the active editor adapter.
         *
         * @param formGuid form guid
         * @param aliasMessage alias message
         */
        public void requireUniqueForm(final String formGuid, final String aliasMessage) {
            if (references.getOrDefault(formGuid, 0) != 1) {
                throw new IllegalArgumentException(aliasMessage);
            }
        }
    }

    private EditorKeyformWriteSupport() {}

    /**
     * Performs require matching native forms on the active editor adapter.
     *
     * @param resolver resolver
     * @param currentSource current source
     * @param source source
     * @param keyformsAlias keyforms alias
     * @param filterByGrid filter by grid
     * @param expectedFormGuids expected form guids
     * @param stale stale
     * @return require matching native forms result
     */
    public static Map<String, Object> requireMatchingNativeForms(
            final VerifiedMemberResolver resolver,
            final Supplier<Object> currentSource,
            final Object source,
            final String keyformsAlias,
            final boolean filterByGrid,
            final Set<String> expectedFormGuids,
            final Supplier<IllegalStateException> stale) {
        final Map<String, Object> nativeForms = EditorKeyformSelectionSupport.nativeForms(
                resolver, currentSource, source, keyformsAlias, filterByGrid, stale);
        if (!nativeForms.keySet().equals(expectedFormGuids)) {
            throw stale.get();
        }
        return nativeForms;
    }

    /**
     * Performs restorable form guids on the active editor adapter.
     *
     * @param cells cells
     * @param morphFormGuids morph form guids
     * @param defaultFormGuid default form guid
     * @param admittedTargets admitted targets
     * @return restorable form guids result
     */
    public static Set<String> restorableFormGuids(
            final List<CellView> cells,
            final Set<String> morphFormGuids,
            final Optional<String> defaultFormGuid,
            final Set<String> admittedTargets) {
        final Map<String, Integer> references = new HashMap<>();
        cells.forEach(cell -> references.merge(cell.formGuid(), 1, Integer::sum));
        final Set<String> restorable = new HashSet<>();
        for (final Map.Entry<String, Integer> entry : references.entrySet()) {
            final String guid = entry.getKey();
            if (morphFormGuids.contains(guid)) {
                continue;
            }
            final boolean independentNonDefault =
                    entry.getValue() == 1 && !EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, guid);
            if (independentNonDefault || admittedTargets.contains(guid)) {
                restorable.add(guid);
            }
        }
        return Set.copyOf(restorable);
    }

    /**
     * Performs has unprotected drift on the active editor adapter.
     *
     * @param writer writer
     * @param beforeForms before forms
     * @param currentForms current forms
     * @param formGuidExtractor form guid extractor
     * @param restorable restorable
     * @return has unprotected drift result
     * @param <F> the f type
     */
    public static <F> boolean hasUnprotectedDrift(
            final EditorKeyformWriter writer,
            final List<F> beforeForms,
            final List<F> currentForms,
            final Function<F, String> formGuidExtractor,
            final Set<String> restorable) {
        if (writer.ownsParentRecovery()) {
            return false;
        }
        for (int i = 0; i < beforeForms.size(); i++) {
            final F old = beforeForms.get(i);
            if (!restorable.contains(formGuidExtractor.apply(old)) && !old.equals(currentForms.get(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Performs write single field on the active editor adapter.
     *
     * @param writer writer
     * @param form form
     * @param formGuid form guid
     * @param property property
     * @param label label
     * @param before before
     * @param expected expected
     * @param checkCurrent check current
     * @param mutation mutation
     * @param readSnapshot read snapshot
     * @param restore restore
     * @param <S> the s type
     */
    public static <S> void writeSingleField(
            final EditorKeyformWriter writer,
            final Object form,
            final String formGuid,
            final String property,
            final String label,
            final S before,
            final S expected,
            final Runnable checkCurrent,
            final Runnable mutation,
            final Supplier<S> readSnapshot,
            final Consumer<Set<String>> restore) {
        final Set<String> admittedTargets = Set.of(formGuid);
        writer.write(
                form,
                property,
                label + " [" + formGuid + "]",
                () -> {
                    checkCurrent.run();
                    mutation.run();
                },
                () -> readSnapshot.get().equals(expected),
                () -> restore.accept(admittedTargets),
                () -> readSnapshot.get().equals(before));
    }

    /**
     * Performs write batch on the active editor adapter.
     *
     * @param writer writer
     * @param anchorForm anchor form
     * @param property property
     * @param actionLabel action label
     * @param layout layout
     * @param expected expected
     * @param verifyIdentities verify identities
     * @param applyMutations apply mutations
     * @param readSnapshot read snapshot
     * @param stale stale
     * @param restore restore
     * @param <S> the s type
     */
    public static <S> void writeBatch(
            final EditorKeyformWriter writer,
            final Object anchorForm,
            final String property,
            final String actionLabel,
            final S layout,
            final S expected,
            final Runnable verifyIdentities,
            final Runnable applyMutations,
            final Supplier<S> readSnapshot,
            final Supplier<IllegalStateException> stale,
            final Runnable restore) {
        writer.write(
                anchorForm,
                property,
                actionLabel,
                () -> {
                    if (!readSnapshot.get().equals(layout)) {
                        throw stale.get();
                    }
                    verifyIdentities.run();
                    applyMutations.run();
                },
                () -> {
                    verifyIdentities.run();
                    return readSnapshot.get().equals(expected);
                },
                () -> {
                    verifyIdentities.run();
                    restore.run();
                },
                () -> readSnapshot.get().equals(layout));
    }

    /**
     * Performs require draw order on the active editor adapter.
     *
     * @param drawOrder draw order
     */
    public static void requireDrawOrder(final int drawOrder) {
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
        }
    }

    /**
     * Performs require unit opacity on the active editor adapter.
     *
     * @param opacity opacity
     */
    public static void requireUnitOpacity(final float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("ordinary opacity outside 0..1");
        }
    }

    /**
     * Performs require stored opacity on the active editor adapter.
     *
     * @param storedOpacity stored opacity
     * @return require stored opacity result
     */
    public static float requireStoredOpacity(final Optional<Float> storedOpacity) {
        final float currentOpacity = storedOpacity.orElseThrow(
                () -> new UnsupportedOperationException("stored ordinary opacity is unknown"));
        if (currentOpacity < 0f || currentOpacity > 1f) {
            throw new UnsupportedOperationException("stored ordinary opacity is outside supported range");
        }
        return currentOpacity;
    }

    /**
     * Performs require stored multiply color on the active editor adapter.
     *
     * @param storedMultiplyColor stored multiply color
     */
    public static void requireStoredMultiplyColor(final Optional<Color> storedMultiplyColor) {
        if (storedMultiplyColor.isEmpty()) {
            throw new UnsupportedOperationException("stored ordinary multiply color is unknown");
        }
    }

    /**
     * Performs require stored screen color on the active editor adapter.
     *
     * @param storedScreenColor stored screen color
     */
    public static void requireStoredScreenColor(final Optional<Color> storedScreenColor) {
        if (storedScreenColor.isEmpty()) {
            throw new UnsupportedOperationException("stored ordinary screen color is unknown");
        }
    }

    /**
     * Performs set native draw order on the active editor adapter.
     *
     * @param resolver resolver
     * @param target target
     * @param drawOrder draw order
     */
    public static void setNativeDrawOrder(
            final VerifiedMemberResolver resolver, final Object target, final int drawOrder) {
        EditorObjectCallSites.withHandles(resolver, handles -> {
            handles.drawableFormSetDrawOrder().invoke(target, drawOrder);
            return null;
        });
    }

    /**
     * Performs set native opacity on the active editor adapter.
     *
     * @param resolver resolver
     * @param target target
     * @param opacity opacity
     */
    public static void setNativeOpacity(
            final VerifiedMemberResolver resolver, final Object target, final float opacity) {
        EditorObjectCallSites.withHandles(resolver, handles -> {
            handles.drawableFormSetOpacity().invoke(target, opacity);
            return null;
        });
    }

    /**
     * Performs set native color on the active editor adapter.
     *
     * @param resolver resolver
     * @param colorAlias color alias
     * @param target target
     * @param color color
     */
    public static void setNativeColor(
            final VerifiedMemberResolver resolver, final String colorAlias, final Object target, final Color color) {
        EditorKeyformSelectionSupport.setNativeColor(resolver, colorAlias, target, color, NULL_COLOR_MESSAGE);
    }

    /**
     * Performs apply batch drawable properties on the active editor adapter.
     *
     * @param resolver resolver
     * @param nativeForm native form
     * @param oldDrawOrder old draw order
     * @param oldOpacity old opacity
     * @param oldMultiplyColor old multiply color
     * @param oldScreenColor old screen color
     * @param newDrawOrder new draw order
     * @param newOpacity new opacity
     * @param newMultiplyColor new multiply color
     * @param newScreenColor new screen color
     */
    public static void applyBatchDrawableProperties(
            final VerifiedMemberResolver resolver,
            final Object nativeForm,
            final int oldDrawOrder,
            final Optional<Float> oldOpacity,
            final Optional<Color> oldMultiplyColor,
            final Optional<Color> oldScreenColor,
            final Integer newDrawOrder,
            final Float newOpacity,
            final Color newMultiplyColor,
            final Color newScreenColor) {
        if (newDrawOrder != null && newDrawOrder != oldDrawOrder) {
            setNativeDrawOrder(resolver, nativeForm, newDrawOrder);
        }
        if (newOpacity != null && Float.compare(newOpacity, oldOpacity.orElseThrow()) != 0) {
            setNativeOpacity(resolver, nativeForm, newOpacity);
        }
        if (newMultiplyColor != null && !newMultiplyColor.equals(oldMultiplyColor.orElseThrow())) {
            setNativeColor(resolver, MULTIPLY_COLOR_ALIAS, nativeForm, newMultiplyColor);
        }
        if (newScreenColor != null && !newScreenColor.equals(oldScreenColor.orElseThrow())) {
            setNativeColor(resolver, SCREEN_COLOR_ALIAS, nativeForm, newScreenColor);
        }
    }

    /**
     * Performs restore drawable properties on the active editor adapter.
     *
     * @param resolver resolver
     * @param targetForm target form
     * @param formGuid form guid
     * @param restorable restorable
     * @param oldDrawOrder old draw order
     * @param currentDrawOrder current draw order
     * @param oldOpacity old opacity
     * @param currentOpacity current opacity
     * @param oldMultiplyColor old multiply color
     * @param currentMultiplyColor current multiply color
     * @param oldScreenColor old screen color
     * @param currentScreenColor current screen color
     * @param restoreOpacity restore opacity
     * @param restoreColor restore color
     * @return restore drawable properties result
     */
    public static boolean restoreDrawableProperties(
            final VerifiedMemberResolver resolver,
            final Supplier<Object> targetForm,
            final String formGuid,
            final Set<String> restorable,
            final int oldDrawOrder,
            final int currentDrawOrder,
            final Optional<Float> oldOpacity,
            final Optional<Float> currentOpacity,
            final Optional<Color> oldMultiplyColor,
            final Optional<Color> currentMultiplyColor,
            final Optional<Color> oldScreenColor,
            final Optional<Color> currentScreenColor,
            final boolean restoreOpacity,
            final boolean restoreColor) {
        if (oldDrawOrder != currentDrawOrder) {
            setNativeDrawOrder(resolver, targetForm.get(), oldDrawOrder);
        }
        if (restoreOpacity && !oldOpacity.equals(currentOpacity)) {
            if (!restorable.contains(formGuid)
                    || oldOpacity.isEmpty()
                    || oldOpacity.get() < 0f
                    || oldOpacity.get() > 1f) {
                return false;
            }
            setNativeOpacity(resolver, targetForm.get(), oldOpacity.get());
        }
        if (restoreColor && !oldMultiplyColor.equals(currentMultiplyColor)) {
            if (!restorable.contains(formGuid) || oldMultiplyColor.isEmpty()) {
                return false;
            }
            setNativeColor(resolver, MULTIPLY_COLOR_ALIAS, targetForm.get(), oldMultiplyColor.get());
        }
        if (restoreColor && !oldScreenColor.equals(currentScreenColor)) {
            if (!restorable.contains(formGuid) || oldScreenColor.isEmpty()) {
                return false;
            }
            setNativeColor(resolver, SCREEN_COLOR_ALIAS, targetForm.get(), oldScreenColor.get());
        }
        return true;
    }

    /**
     * Per-form rollback callback invoked for each snapshot form during recovery.
     *
     * @param <F> snapshot form type
     */
    @FunctionalInterface
    public interface FormRestorer<F> {
        /**
         * Restores a single form from {@code current} back to {@code old}.
         *
         * @param old snapshot form before the write
         * @param current snapshot form observed during recovery
         * @param restorable restorable form GUID domain
         * @return {@code true} to continue restoring remaining forms, or {@code false} to abort recovery
         */
        boolean restore(F old, F current, Set<String> restorable);
    }

    /**
     * Single-field write sink for drawable keyform property mutations.
     *
     * @param <S> authoring snapshot type
     */
    @FunctionalInterface
    public interface DrawableSingleFieldWriter<S> {
        /**
         * Executes a transactional single-field write with postcondition verification and rollback.
         *
         * @param before snapshot before mutation
         * @param expected expected snapshot after mutation
         * @param property logical property name
         * @param label undo/action label
         * @param mutation native mutation callback
         * @param restoreOpacity whether rollback may restore opacity
         * @param restoreColor whether rollback may restore colors
         */
        void write(
                S before,
                S expected,
                String property,
                String label,
                Runnable mutation,
                boolean restoreOpacity,
                boolean restoreColor);
    }

    /**
     * Stateless descriptor bridging a drawable authoring snapshot and form model to shared write and
     * rollback templates.
     *
     * @param objectLabel object label used in host dispatch and action messages
     * @param forms snapshot forms extractor
     * @param formGuid form GUID extractor
     * @param drawOrder draw order extractor
     * @param opacity opacity extractor
     * @param multiplyColor multiply color extractor
     * @param screenColor screen color extractor
     * @param withDrawOrder form updater for draw order
     * @param withOpacity form updater for opacity
     * @param withMultiplyColor form updater for multiply color
     * @param withScreenColor form updater for screen color
     * @param withForms snapshot updater replacing its form list
     * @param axisViews axis view converter
     * @param cellViews cell view converter
     * @param morphFormGuids morph form GUID extractor
     * @param sameLayout layout equality predicate
     * @param stale stale-state exception factory
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public record DrawableSnapshotAdapter<S, F>(
            String objectLabel,
            Function<S, List<F>> forms,
            Function<F, String> formGuid,
            ToIntFunction<F> drawOrder,
            Function<F, Optional<Float>> opacity,
            Function<F, Optional<Color>> multiplyColor,
            Function<F, Optional<Color>> screenColor,
            BiFunction<F, Integer, F> withDrawOrder,
            BiFunction<F, Optional<Float>, F> withOpacity,
            BiFunction<F, Optional<Color>, F> withMultiplyColor,
            BiFunction<F, Optional<Color>, F> withScreenColor,
            BiFunction<S, List<F>, S> withForms,
            Function<S, List<AxisView>> axisViews,
            Function<S, List<CellView>> cellViews,
            Function<S, Set<String>> morphFormGuids,
            BiPredicate<S, S> sameLayout,
            Supplier<IllegalStateException> stale) {}

    /**
     * Per-keyform single-property write session collaborators for drawable keyform edits.
     *
     * @param resolver verified member resolver
     * @param form native keyform object
     * @param formGuid selected form GUID
     * @param authorizeWrite base write authorization check
     * @param authorizeOpacityWrite opacity write authorization check
     * @param authorizeColorWrite color write authorization check
     * @param requireTransaction active transaction check
     * @param guardDefaultKeyform object-specific default-keyform write policy check
     * @param checkCurrent current-session freshness check returning the live snapshot
     * @param singleWriter transactional single-field write sink
     * @param <S> authoring snapshot type
     */
    public record DrawableSingleWriteSession<S>(
            VerifiedMemberResolver resolver,
            Object form,
            String formGuid,
            Runnable authorizeWrite,
            Runnable authorizeOpacityWrite,
            Runnable authorizeColorWrite,
            Runnable requireTransaction,
            Runnable guardDefaultKeyform,
            Supplier<S> checkCurrent,
            DrawableSingleFieldWriter<S> singleWriter) {}

    /**
     * Converts snapshot axes into shared {@link AxisView} instances.
     *
     * @param axes snapshot axes
     * @param parameterGuid parameter GUID extractor
     * @param defaultValue default value extractor
     * @param keys declared keys extractor
     * @param <A> axis type
     * @return converted axis views
     */
    public static <A> List<AxisView> axisViews(
            final List<A> axes,
            final Function<A, String> parameterGuid,
            final Function<A, Float> defaultValue,
            final Function<A, List<Float>> keys) {
        return axes.stream()
                .map(a -> new AxisView(parameterGuid.apply(a), defaultValue.apply(a), keys.apply(a)))
                .toList();
    }

    /**
     * Converts snapshot cells into shared {@link CellView} instances.
     *
     * @param cells snapshot cells
     * @param formGuid cell form GUID extractor
     * @param coordinates cell coordinates extractor
     * @param parameterGuid coordinate parameter GUID extractor
     * @param value coordinate value extractor
     * @param <C> cell type
     * @param <K> coordinate type
     * @return converted cell views
     */
    public static <C, K> List<CellView> cellViews(
            final List<C> cells,
            final Function<C, String> formGuid,
            final Function<C, List<K>> coordinates,
            final Function<K, String> parameterGuid,
            final Function<K, Float> value) {
        return cells.stream()
                .map(c -> new CellView(
                        formGuid.apply(c),
                        EditorKeyformSelectionSupport.coordinateViews(coordinates.apply(c), parameterGuid, value)))
                .toList();
    }

    /**
     * Extracts the set of form GUIDs referenced by morph keys.
     *
     * @param morphKeys snapshot morph keys
     * @param formGuid morph key form GUID extractor
     * @param <M> morph key type
     * @return set of morph form GUIDs
     */
    public static <M> Set<String> morphFormGuids(final List<M> morphKeys, final Function<M, String> formGuid) {
        return morphKeys.stream().map(formGuid).collect(Collectors.toSet());
    }

    /**
     * Compares two form lists for identical form GUID sequence order.
     *
     * @param beforeForms forms before the operation
     * @param afterForms forms after the operation
     * @param formGuid form GUID extractor
     * @param <F> form type
     * @return {@code true} when both lists contain the exact same form GUIDs in the same order
     */
    public static <F> boolean sameFormGuidOrder(
            final List<F> beforeForms, final List<F> afterForms, final Function<F, String> formGuid) {
        if (beforeForms.size() != afterForms.size()) {
            return false;
        }
        for (int i = 0; i < beforeForms.size(); i++) {
            if (!formGuid.apply(beforeForms.get(i)).equals(formGuid.apply(afterForms.get(i)))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a new list with the form matching {@code targetFormGuid} transformed by {@code updater}.
     *
     * @param forms existing forms
     * @param formGuid form GUID extractor
     * @param targetFormGuid target form GUID
     * @param updater replacement function for the matching form
     * @param <F> form type
     * @return updated immutable form list
     */
    public static <F> List<F> replaceForm(
            final List<F> forms,
            final Function<F, String> formGuid,
            final String targetFormGuid,
            final UnaryOperator<F> updater) {
        return forms.stream()
                .map(value -> formGuid.apply(value).equals(targetFormGuid) ? updater.apply(value) : value)
                .toList();
    }

    /**
     * Reads a live authoring snapshot after confirming the underlying native source reference is unchanged.
     *
     * @param currentSource live source supplier
     * @param expectedSource pinned source reference
     * @param reader snapshot reader
     * @param stale stale-state exception factory
     * @param <S> authoring snapshot type
     * @return live authoring snapshot
     */
    public static <S> S readSnapshot(
            final Supplier<Object> currentSource,
            final Object expectedSource,
            final Supplier<S> reader,
            final Supplier<IllegalStateException> stale) {
        if (currentSource.get() != expectedSource) {
            throw stale.get();
        }
        return reader.get();
    }

    /**
     * Validates that the live snapshot still matches the pinned layout, keyform selection, and native form identity.
     *
     * @param layout pinned layout snapshot
     * @param readSnapshot live snapshot reader
     * @param sameLayout layout equality predicate
     * @param axisViews axis view converter
     * @param cellViews cell view converter
     * @param morphFormGuids morph form GUID extractor
     * @param selection pinned keyform selection
     * @param objectLabel object label for selection validation
     * @param formByGuid native form lookup by GUID
     * @param expectedForm pinned native form identity
     * @param stale stale-state exception factory
     * @param <S> authoring snapshot type
     * @return verified live snapshot
     */
    public static <S> S requireCurrentSnapshot(
            final S layout,
            final Supplier<S> readSnapshot,
            final BiPredicate<S, S> sameLayout,
            final Function<S, List<AxisView>> axisViews,
            final Function<S, List<CellView>> cellViews,
            final Function<S, Set<String>> morphFormGuids,
            final Selection selection,
            final String objectLabel,
            final Function<String, Object> formByGuid,
            final Object expectedForm,
            final Supplier<IllegalStateException> stale) {
        final S now = readSnapshot.get();
        if (!sameLayout.test(layout, now)
                || !selection.equals(EditorKeyformSelectionSupport.select(
                        axisViews.apply(now),
                        cellViews.apply(now),
                        morphFormGuids.apply(now),
                        selection.coordinates(),
                        objectLabel,
                        false))
                || formByGuid.apply(selection.formGuid()) != expectedForm) {
            throw stale.get();
        }
        return now;
    }

    /**
     * Looks up a form in {@code forms} by GUID or throws {@code stale}.
     *
     * @param forms snapshot forms
     * @param formGuid form GUID extractor
     * @param targetFormGuid target form GUID
     * @param stale stale-state exception factory
     * @param <F> form type
     * @return matching form
     */
    public static <F> F requireFormByGuid(
            final List<F> forms,
            final Function<F, String> formGuid,
            final String targetFormGuid,
            final Supplier<IllegalStateException> stale) {
        return forms.stream()
                .filter(value -> formGuid.apply(value).equals(targetFormGuid))
                .findFirst()
                .orElseThrow(stale);
    }

    /**
     * Dispatches a host-thread read of the keyform's validated coordinates.
     *
     * @param objectLabel object label for dispatch
     * @param checkCurrent session freshness check
     * @param selection pinned keyform selection
     * @param coordinateFactory coordinate constructor
     * @param <K> coordinate type
     * @return validated keyform coordinates
     */
    public static <K> List<K> readCoordinates(
            final String objectLabel,
            final Runnable checkCurrent,
            final Selection selection,
            final BiFunction<String, Float, K> coordinateFactory) {
        return EditorHostThread.dispatch(objectLabel + " keyform coordinates", () -> {
            checkCurrent.run();
            return EditorKeyformSelectionSupport.toCoordinates(selection.coordinates(), coordinateFactory);
        });
    }

    /**
     * Dispatches a host-thread read of the keyform's current form snapshot.
     *
     * @param objectLabel object label for dispatch
     * @param checkCurrent session freshness check returning live snapshot
     * @param targetForm target form extractor
     * @param <S> authoring snapshot type
     * @param <F> form type
     * @return current form snapshot
     */
    public static <S, F> F readFormSnapshot(
            final String objectLabel, final Supplier<S> checkCurrent, final Function<S, F> targetForm) {
        return EditorHostThread.dispatch(objectLabel + " keyform snapshot", () -> targetForm.apply(checkCurrent.get()));
    }

    /**
     * Dispatches a host-thread check for whether the keyform is the object's default keyform.
     *
     * @param objectLabel object label for dispatch
     * @param checkCurrent session freshness check
     * @param defaultFormGuid optional default form GUID
     * @param selection pinned keyform selection
     * @return {@code true} when the selected form is the default keyform
     */
    public static boolean isDefaultKeyform(
            final String objectLabel,
            final Runnable checkCurrent,
            final Optional<String> defaultFormGuid,
            final Selection selection) {
        return EditorHostThread.dispatch(objectLabel + " default keyform identity", () -> {
            checkCurrent.run();
            return EditorKeyformSelectionSupport.isDefaultForm(defaultFormGuid, selection.formGuid());
        });
    }

    /**
     * Executes the shared snapshot rollback skeleton: verifies layout stability, computes the restorable
     * form domain, aborts on unprotected drift, and restores each form in order.
     *
     * @param writer keyform writer owning transaction/recovery policy
     * @param before snapshot captured before the write
     * @param readSnapshot live snapshot reader
     * @param sameLayout layout equality predicate
     * @param cellViews cell view converter
     * @param morphFormGuids morph form GUID extractor
     * @param defaultFormGuid optional default form GUID
     * @param admittedTargets explicitly admitted target form GUIDs
     * @param formsExtractor snapshot forms extractor
     * @param formGuidExtractor form GUID extractor
     * @param stale stale-state exception factory
     * @param restoreForm per-form recovery callback
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public static <S, F> void restoreSnapshot(
            final EditorKeyformWriter writer,
            final S before,
            final Supplier<S> readSnapshot,
            final BiPredicate<S, S> sameLayout,
            final Function<S, List<CellView>> cellViews,
            final Function<S, Set<String>> morphFormGuids,
            final Optional<String> defaultFormGuid,
            final Set<String> admittedTargets,
            final Function<S, List<F>> formsExtractor,
            final Function<F, String> formGuidExtractor,
            final Supplier<IllegalStateException> stale,
            final FormRestorer<F> restoreForm) {
        final S now = readSnapshot.get();
        if (!sameLayout.test(before, now)) {
            throw stale.get();
        }
        final Set<String> restorable = restorableFormGuids(
                cellViews.apply(before), morphFormGuids.apply(before), defaultFormGuid, admittedTargets);
        final List<F> beforeForms = formsExtractor.apply(before);
        final List<F> currentForms = formsExtractor.apply(now);
        // KEYFORM_EDIT snapshots every member. Restore its ordinary editable domain plus explicitly
        // admitted default/shared targets, not just our last field: native abort may already have
        // reverted earlier contributions. Never repair un-targeted protected (default/shared/morph/non-grid) forms.
        if (hasUnprotectedDrift(writer, beforeForms, currentForms, formGuidExtractor, restorable)) {
            return; // Complete restored() remains false; the coordinator reports recovery failure.
        }
        for (int i = 0; i < beforeForms.size(); i++) {
            if (!restoreForm.restore(beforeForms.get(i), currentForms.get(i), restorable)) {
                return;
            }
        }
    }

    /**
     * Executes the shared drawable snapshot rollback skeleton, invoking object-specific geometry
     * recovery followed by shared drawable property restoration for each form.
     *
     * @param writer keyform writer owning transaction/recovery policy
     * @param resolver verified member resolver
     * @param adapter drawable snapshot adapter
     * @param before snapshot captured before the write
     * @param readSnapshot live snapshot reader
     * @param defaultFormGuid optional default form GUID
     * @param admittedTargets explicitly admitted target form GUIDs
     * @param formByGuid native form lookup by GUID
     * @param restoreOpacity whether rollback may restore opacity
     * @param restoreColor whether rollback may restore colors
     * @param restoreGeometry object-specific geometry recovery callback receiving {@code (old, current)}
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public static <S, F> void restoreDrawableSnapshot(
            final EditorKeyformWriter writer,
            final VerifiedMemberResolver resolver,
            final DrawableSnapshotAdapter<S, F> adapter,
            final S before,
            final Supplier<S> readSnapshot,
            final Optional<String> defaultFormGuid,
            final Set<String> admittedTargets,
            final Function<String, Object> formByGuid,
            final boolean restoreOpacity,
            final boolean restoreColor,
            final BiConsumer<F, F> restoreGeometry) {
        restoreSnapshot(
                writer,
                before,
                readSnapshot,
                adapter.sameLayout(),
                adapter.cellViews(),
                adapter.morphFormGuids(),
                defaultFormGuid,
                admittedTargets,
                adapter.forms(),
                adapter.formGuid(),
                adapter.stale(),
                (old, current, restorable) -> {
                    restoreGeometry.accept(old, current);
                    final String guid = adapter.formGuid().apply(old);
                    return restoreDrawableProperties(
                            resolver,
                            () -> formByGuid.apply(guid),
                            guid,
                            restorable,
                            adapter.drawOrder().applyAsInt(old),
                            adapter.drawOrder().applyAsInt(current),
                            adapter.opacity().apply(old),
                            adapter.opacity().apply(current),
                            adapter.multiplyColor().apply(old),
                            adapter.multiplyColor().apply(current),
                            adapter.screenColor().apply(old),
                            adapter.screenColor().apply(current),
                            restoreOpacity,
                            restoreColor);
                });
    }

    /**
     * Executes the shared drawable single-keyform draw order write flow.
     *
     * @param adapter drawable snapshot adapter
     * @param session single-property write session
     * @param drawOrder target draw order
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public static <S, F> void setDrawOrder(
            final DrawableSnapshotAdapter<S, F> adapter,
            final DrawableSingleWriteSession<S> session,
            final int drawOrder) {
        requireDrawOrder(drawOrder);
        EditorHostThread.dispatch(adapter.objectLabel() + " stored keyform draw order edit", () -> {
            session.authorizeWrite().run();
            session.requireTransaction().run();
            final S before = session.checkCurrent().get();
            session.guardDefaultKeyform().run();
            final F targetForm = requireFormByGuid(
                    adapter.forms().apply(before), adapter.formGuid(), session.formGuid(), adapter.stale());
            if (adapter.drawOrder().applyAsInt(targetForm) == drawOrder) {
                return null;
            }
            final List<F> forms = replaceForm(
                    adapter.forms().apply(before),
                    adapter.formGuid(),
                    session.formGuid(),
                    value -> adapter.withDrawOrder().apply(value, drawOrder));
            final S expected = adapter.withForms().apply(before, forms);
            session.singleWriter()
                    .write(
                            before,
                            expected,
                            "drawOrder",
                            "Set " + adapter.objectLabel() + " keyform draw order",
                            () -> setNativeDrawOrder(session.resolver(), session.form(), drawOrder),
                            false,
                            false);
            return null;
        });
    }

    /**
     * Executes the shared drawable single-keyform opacity write flow.
     *
     * @param adapter drawable snapshot adapter
     * @param session single-property write session
     * @param opacity target opacity in {@code [0, 1]}
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public static <S, F> void setOpacity(
            final DrawableSnapshotAdapter<S, F> adapter,
            final DrawableSingleWriteSession<S> session,
            final float opacity) {
        requireUnitOpacity(opacity);
        EditorHostThread.dispatch(adapter.objectLabel() + " stored keyform opacity edit", () -> {
            session.authorizeWrite().run();
            session.authorizeOpacityWrite().run();
            session.requireTransaction().run();
            final S before = session.checkCurrent().get();
            session.guardDefaultKeyform().run();
            final F targetForm = requireFormByGuid(
                    adapter.forms().apply(before), adapter.formGuid(), session.formGuid(), adapter.stale());
            final float currentOpacity = requireStoredOpacity(adapter.opacity().apply(targetForm));
            if (Float.compare(currentOpacity, opacity) == 0) {
                return null;
            }
            final List<F> forms = replaceForm(
                    adapter.forms().apply(before),
                    adapter.formGuid(),
                    session.formGuid(),
                    value -> adapter.withOpacity().apply(value, Optional.of(opacity)));
            final S expected = adapter.withForms().apply(before, forms);
            session.singleWriter()
                    .write(
                            before,
                            expected,
                            "opacity",
                            "Set " + adapter.objectLabel() + " keyform opacity",
                            () -> setNativeOpacity(session.resolver(), session.form(), opacity),
                            true,
                            false);
            return null;
        });
    }

    /**
     * Executes the shared drawable single-keyform multiply color write flow.
     *
     * @param adapter drawable snapshot adapter
     * @param session single-property write session
     * @param color target multiply color
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public static <S, F> void setMultiplyColor(
            final DrawableSnapshotAdapter<S, F> adapter,
            final DrawableSingleWriteSession<S> session,
            final Color color) {
        EditorKeyformSelectionSupport.requireUnitColor(color, "multiplyColor");
        setSingleColor(
                adapter,
                session,
                color,
                adapter.objectLabel() + " stored keyform multiply color edit",
                "multiplyColor",
                "Set " + adapter.objectLabel() + " keyform multiply color",
                MULTIPLY_COLOR_ALIAS,
                true);
    }

    /**
     * Executes the shared drawable single-keyform screen color write flow.
     *
     * @param adapter drawable snapshot adapter
     * @param session single-property write session
     * @param color target screen color
     * @param <S> authoring snapshot type
     * @param <F> snapshot form type
     */
    public static <S, F> void setScreenColor(
            final DrawableSnapshotAdapter<S, F> adapter,
            final DrawableSingleWriteSession<S> session,
            final Color color) {
        EditorKeyformSelectionSupport.requireUnitColor(color, "screenColor");
        setSingleColor(
                adapter,
                session,
                color,
                adapter.objectLabel() + " stored keyform screen color edit",
                "screenColor",
                "Set " + adapter.objectLabel() + " keyform screen color",
                SCREEN_COLOR_ALIAS,
                false);
    }

    private static <S, F> void setSingleColor(
            final DrawableSnapshotAdapter<S, F> adapter,
            final DrawableSingleWriteSession<S> session,
            final Color color,
            final String dispatchLabel,
            final String property,
            final String actionLabel,
            final String colorAlias,
            final boolean multiply) {
        EditorHostThread.dispatch(dispatchLabel, () -> {
            session.authorizeWrite().run();
            session.authorizeColorWrite().run();
            session.requireTransaction().run();
            final S before = session.checkCurrent().get();
            session.guardDefaultKeyform().run();
            final F old = requireFormByGuid(
                    adapter.forms().apply(before), adapter.formGuid(), session.formGuid(), adapter.stale());
            final Color currentColor = (multiply
                            ? adapter.multiplyColor().apply(old)
                            : adapter.screenColor().apply(old))
                    .orElseThrow(() -> new UnsupportedOperationException("stored ordinary color is unknown"));
            if (currentColor.equals(color)) {
                return null;
            }
            final List<F> forms = replaceForm(
                    adapter.forms().apply(before),
                    adapter.formGuid(),
                    session.formGuid(),
                    value -> multiply
                            ? adapter.withMultiplyColor().apply(value, Optional.of(color))
                            : adapter.withScreenColor().apply(value, Optional.of(color)));
            final S expected = adapter.withForms().apply(before, forms);
            session.singleWriter()
                    .write(
                            before,
                            expected,
                            property,
                            actionLabel,
                            () -> setNativeColor(session.resolver(), colorAlias, session.form(), color),
                            false,
                            true);
            return null;
        });
    }
}
