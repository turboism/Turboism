package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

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
}
