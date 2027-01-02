package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Contract test for single-leaf multi-attribute folding.
 *
 * <p>Four decoders emit several property changes for one subject inside one leaf: a BlendShape
 * parameter edit ({@code MorphTargetUndoDecoder#decodeParam}), the Warp and Rotation deformer form
 * snapshots in {@link ListUndoDecoder}, and a parameter definition edit
 * ({@code ParameterSnapshotUndoDecoder#decodeParameter}). {@link NativeHistoryOperations} folds one
 * leaf's changes pairwise through {@link NativeHistoryOperationCatalog#combineOperations}, so any
 * pair the catalog does not relate silently degrades the whole entry to
 * {@link CubismOperation#EXECUTE_EDITOR_COMMAND} and drops the subject.</p>
 *
 * <p>This test enumerates every combination those decoders can emit — each ordered pair plus the
 * whole decoder emission order — and requires a precise operation with the subject preserved. It
 * also pins the operation each family dominates to, so a later rule edit cannot silently redefine
 * the semantic of a multi-attribute edit.</p>
 */
class MultiAttributeFoldingContractTest {

    /**
     * One decoder family: the target type whose leaf carries the properties, and the properties the
     * decoder emits together for a single edit.
     */
    private record DecoderFamily(
            String decoder, String targetType, CubismOperation expectedOperation, List<String> properties) {

        @Override
        public String toString() {
            return decoder + " (" + targetType + ")";
        }
    }

    private static final String TARGET_ID = "subject-1";

    private static final List<DecoderFamily> DECODER_FAMILIES = List.of(
            new DecoderFamily(
                    "MorphTargetUndoDecoder.decodeParam",
                    "MORPH_TARGET",
                    CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                    List.of("parameterGuid", "keyValue")),
            new DecoderFamily(
                    "ListUndoDecoder warp deformer form",
                    "WARP_DEFORMER",
                    CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                    List.of("opacity", "multiplyColor", "screenColor", "controlPointPositions")),
            new DecoderFamily(
                    "ListUndoDecoder rotation deformer form",
                    "ROTATION_DEFORMER",
                    CubismOperation.REPLACE_ROTATION_DEFORMER_FORM,
                    List.of(
                            "opacity",
                            "multiplyColor",
                            "screenColor",
                            "angle",
                            "origin",
                            "scale",
                            "reflectX",
                            "reflectY")),
            new DecoderFamily(
                    "ParameterSnapshotUndoDecoder.decodeParameter",
                    "PARAMETER",
                    CubismOperation.UPDATE_PARAMETER_DEFINITION,
                    List.of(
                            "name",
                            "defaultValue",
                            "minValue",
                            "maxValue",
                            "repeat",
                            "id",
                            "description",
                            "combined",
                            "parentGroupGuid",
                            "decimalPlaces",
                            "snapEpsilon",
                            "paramType")));

    @Test
    void everyDecoderEmittedPropertyCombinationFoldsToAPreciseOperation() {
        final NativeHistoryOperationCatalog catalog = NativeHistoryOperationCatalog.instance();
        assertTrue(catalog.isLoaded(), "editor-history-operations.json must load cleanly");

        for (final DecoderFamily family : DECODER_FAMILIES) {
            final List<String> properties = family.properties();
            for (final String property : properties) {
                assertTrue(
                        catalog.operationForProperty(family.targetType(), HistoryChange.Operation.SET, property)
                                .isPresent(),
                        family + " emits property '" + property + "' missing from the operation catalog");
            }
            // 1. Every ordered pair the leaf can hold folds on its own.
            for (final String first : properties) {
                for (final String second : properties) {
                    if (first.equals(second)) {
                        continue;
                    }
                    final NativeHistoryOperations.Resolution resolution =
                            NativeHistoryOperations.resolve(leaf(family.targetType(), List.of(first, second)));
                    assertNotEquals(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            resolution.operation(),
                            family + " degraded to the generic command for " + first + " + " + second);
                    assertEquals(
                            Optional.of(TARGET_ID),
                            resolution.subjectId(),
                            family + " lost the subject for " + first + " + " + second);
                }
            }
            // 2. The full emission order and its reverse resolve to the family's dominant operation.
            assertEquals(
                    new NativeHistoryOperations.Resolution(family.expectedOperation(), Optional.of(TARGET_ID)),
                    NativeHistoryOperations.resolve(leaf(family.targetType(), properties)),
                    family + " did not fold its full emission");
            final List<String> reversed = new ArrayList<>(properties);
            Collections.reverse(reversed);
            assertEquals(
                    new NativeHistoryOperations.Resolution(family.expectedOperation(), Optional.of(TARGET_ID)),
                    NativeHistoryOperations.resolve(leaf(family.targetType(), reversed)),
                    family + " folded its full emission order-dependently");
        }
    }

    @Test
    void everyPropertySubsetOfEveryDecoderFamilyFoldsToTheFamilyOperation() {
        for (final DecoderFamily family : DECODER_FAMILIES) {
            final List<String> properties = family.properties();
            final int combinations = 1 << properties.size();
            assertTrue(combinations <= 4096, "Subset enumeration must stay bounded for " + family);
            for (int mask = 1; mask < combinations; mask++) {
                final List<String> subset = new ArrayList<>(Integer.bitCount(mask));
                for (int index = 0; index < properties.size(); index++) {
                    if ((mask & (1 << index)) != 0) {
                        subset.add(properties.get(index));
                    }
                }
                final NativeHistoryOperations.Resolution resolution =
                        NativeHistoryOperations.resolve(leaf(family.targetType(), subset));
                assertNotEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolution.operation(),
                        family + " degraded to the generic command for " + subset);
                assertEquals(
                        Optional.of(TARGET_ID), resolution.subjectId(), family + " lost the subject for " + subset);
            }
        }
    }

    @Test
    void combinationsOutsideTheDeformerAndParameterFamiliesStillDegradeToTheGenericCommand() {
        // Negative control: an ArtMesh drawable-form snapshot mixes the drawable opacity with the
        // keyform draw order, two channels no rule relates. The enumeration above must be able to
        // observe degradation, otherwise it could pass while proving nothing.
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(leaf("ART_MESH", List.of("opacity", "drawOrder")))
                        .operation());
    }

    @Test
    void decoderFamiliesStillDeclareTheFineGrainedOperationsTheyFold() {
        final NativeHistoryOperationCatalog catalog = NativeHistoryOperationCatalog.instance();
        final Set<CubismOperation> morphKeyformMembers =
                catalog.operationFamilies().get("MORPH_KEYFORM").members();
        assertEquals(
                Optional.of(CubismOperation.UPDATE_BLEND_SHAPE_BINDING),
                catalog.operationFamilies().get("MORPH_KEYFORM").collapseTo());
        assertTrue(
                morphKeyformMembers.contains(CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM),
                "MORPH_KEYFORM must cover the BlendShape keyform property operation");
        // Every deformer property-family member folds with the deformer form/grid replacement it
        // can share a leaf with, instead of only the general property update.
        for (final CubismOperation member :
                catalog.operationFamilies().get("DEFORMER_PROPERTIES").members()) {
            for (final CubismOperation formOperation : List.of(
                    CubismOperation.REPLACE_WARP_DEFORMER_GRID, CubismOperation.REPLACE_ROTATION_DEFORMER_FORM)) {
                assertEquals(
                        formOperation,
                        catalog.combineOperations(member, formOperation, null),
                        "DEFORMER_PROPERTIES member " + member + " must fold with " + formOperation);
            }
        }
    }

    private static HistoryEntryDetail leaf(final String targetType, final List<String> properties) {
        final List<HistoryChange> changes = new ArrayList<>(properties.size());
        for (final String property : properties) {
            changes.add(change(property));
        }
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(TARGET_ID), Optional.of(TARGET_ID))),
                changes,
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryChange change(final String property) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of("before"),
                Optional.of("after"),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
    }
}
