package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Automated contract parity tests ensuring {@link SemanticHistoryOperationCatalog},
 * {@link EditorHistorySemanticSelectorContract}, runtime decoders, and
 * {@link NativeHistoryOperations} stay aligned as new targets or properties are added.
 */
class SemanticHistoryContractParityTest {

    private static final Set<String> BOUNDED_COLLECTION_PROPERTIES =
            Set.of("vertexPositions", "controlPointPositions", "meshTopology", "formAnimation");

    private static final Set<String> EXPECTED_UNMAPPED_OPERATION_PAIRS = Set.of();

    private static final Set<String> EXPLICIT_GENERIC_FALLBACK_PAIRS = Set.of("DOCUMENT.genericUndo");

    @Test
    void everyCatalogedScalarPropertyIsAllowlistedInPropertyUndoDecoderAndBoundedCollectionsStayExcluded() {
        final Set<String> allowlisted = PropertyUndoDecoder.allowlistedProperties();

        for (final SemanticHistoryOperationCatalog.Descriptor descriptor :
                SemanticHistoryOperationCatalog.descriptors()) {
            final String property = descriptor.property();
            if (descriptor.valueKind() == SemanticHistoryOperationCatalog.ValueKind.BOUNDED_COLLECTION) {
                assertFalse(
                        allowlisted.contains(property),
                        "BOUNDED_COLLECTION property must stay excluded from PropertyUndoDecoder: " + property);
                assertTrue(
                        BOUNDED_COLLECTION_PROPERTIES.contains(property),
                        "Unexpected BOUNDED_COLLECTION property without explicit decoder ownership: " + property);
            } else {
                assertTrue(
                        allowlisted.contains(property),
                        "Cataloged scalar/target-id property missing from PropertyUndoDecoder allowlist: "
                                + descriptor.targetType()
                                + "."
                                + property);
            }
        }
    }

    @Test
    void everyAllowlistedPropertyInPropertyUndoDecoderExistsInCatalog() {
        final Set<String> catalogProperties = SemanticHistoryOperationCatalog.properties();
        for (final String allowlisted : PropertyUndoDecoder.allowlistedProperties()) {
            assertTrue(
                    catalogProperties.contains(allowlisted),
                    "PropertyUndoDecoder allowlist entry is not declared in SemanticHistoryOperationCatalog: "
                            + allowlisted);
        }
    }

    @Test
    void everyCatalogedPairHasExplicitNativeHistoryOperationDisposition() {
        assertTrue(
                EXPECTED_UNMAPPED_OPERATION_PAIRS.isEmpty(), "Implicit unmapped operation allowlist must remain empty");
        assertTrue(
                NativeHistoryOperationCatalog.instance().isLoaded(),
                "Declarative editor-history-operations.json catalog must load cleanly");
        for (final SemanticHistoryOperationCatalog.Descriptor descriptor :
                SemanticHistoryOperationCatalog.descriptors()) {
            final String key = descriptor.targetType() + "." + descriptor.property();
            final HistoryChange.Operation changeOp = "translation".equals(descriptor.property())
                    ? HistoryChange.Operation.MOVE
                    : HistoryChange.Operation.SET;
            final Optional<CubismOperation> declared = NativeHistoryOperationCatalog.instance()
                    .operationForProperty(descriptor.targetType(), changeOp, descriptor.property());
            assertTrue(
                    declared.isPresent(),
                    "Cataloged pair is missing an explicit entry in editor-history-operations.json: " + key);
            final HistoryEditContext.Kind scope;
            if (descriptor.supports(HistoryEditContext.Kind.OBJECT)) {
                scope = HistoryEditContext.Kind.OBJECT;
            } else if (descriptor.supports(HistoryEditContext.Kind.DEFAULT_FORM)) {
                scope = HistoryEditContext.Kind.DEFAULT_FORM;
            } else {
                scope = descriptor.supportedScopes().iterator().next();
            }
            final HistoryTarget target = "DOCUMENT".equals(descriptor.targetType())
                    ? new HistoryTarget("DOCUMENT", Optional.empty(), Optional.empty())
                    : new HistoryTarget(descriptor.targetType(), Optional.of("obj-1"), Optional.of("Obj 1"));
            final Optional<String> before =
                    changeOp == HistoryChange.Operation.MOVE ? Optional.empty() : Optional.of("before");
            final Optional<String> after = Optional.of("after");
            final HistoryEntryDetail detail = new HistoryEntryDetail(
                    "Edit",
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(new HistoryChange(
                            changeOp,
                            Optional.of(0),
                            Optional.of(descriptor.property()),
                            before,
                            after,
                            new HistoryEditContext(scope, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.empty());

            final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
            if (EXPLICIT_GENERIC_FALLBACK_PAIRS.contains(key)) {
                assertEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        declared.orElseThrow(),
                        "Explicit fallback pair must declare EXECUTE_EDITOR_COMMAND: " + key);
                assertEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolution.operation(),
                        "Expected explicit conservative generic fallback for " + key);
            } else {
                assertNotEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolution.operation(),
                        "Cataloged pair lacks a typed CubismOperation mapping in NativeHistoryOperations: " + key);
            }
        }
    }

    @Test
    void artPathSelectorsAreIncludedInRequiredHistoryContractSets() {
        assertTrue(EditorHistorySemanticSelectorContract.PART_MEMBERSHIP_REQUIRED_ALIASES.contains(
                "cubism.editor-model.art-path-source.class"));
        assertTrue(EditorHistorySemanticSelectorContract.BASIC_DATA_REQUIRED_ALIASES.contains(
                "cubism.editor-model.art-path-source.class"));
        assertTrue(EditorHistorySemanticSelectorContract.KEYFORM_GRID_REQUIRED_ALIASES.contains(
                "cubism.editor-model.art-path-source.class"));
        assertTrue(EditorHistorySemanticSelectorContract.ART_PATH_FORM_REQUIRED_ALIASES.contains(
                "cubism.editor-history.semantic.art-path-form.source"));
        assertTrue(EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES.contains(
                "cubism.editor-history.semantic.basic-data.art-path.class"));
        assertTrue(EditorHistorySemanticSelectorContract.REQUIRED_ALIASES.containsAll(
                EditorHistorySemanticSelectorContract.ART_PATH_FORM_REQUIRED_ALIASES));
        assertTrue(EditorHistorySemanticSelectorContract.REQUIRED_ALIASES.containsAll(
                EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES));
    }

    @Test
    void newlyMappedSemanticOperationsResolveAsExpected() {
        assertMapped("ART_MESH", "culling", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("GLUE", "intensity", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "drawableA", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "drawableB", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("ART_PATH", "translation", HistoryChange.Operation.MOVE, CubismOperation.MOVE_DRAWABLE);
        assertMapped("ART_PATH", "opacity", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_OPACITY);
        assertMapped("ART_PATH", "drawOrder", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_DRAW_ORDER);
        assertMapped(
                "ART_PATH",
                "controlPointPositions",
                HistoryChange.Operation.SET,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        assertMapped("ART_PATH", "visible", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_VISIBLE);
        assertMapped("ART_PATH", "locked", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_LOCKED);
        assertMapped("ART_PATH", "name", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_NAME);
        assertMapped("ART_PATH", "id", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_ID);
        assertMapped("ART_PATH", "brushGuid", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_BRUSH_GUID);
        assertMapped("ART_PATH", "curveType", HistoryChange.Operation.SET, CubismOperation.SET_ART_PATH_CURVE_TYPE);

        for (final String targetType :
                List.of("ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER", "PART", "GLUE")) {
            assertMapped(targetType, "keyforms", HistoryChange.Operation.SET, CubismOperation.BIND_PARAMETER);
        }

        // Previously omitted 15 core properties
        assertMapped("ART_MESH", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("ART_MESH", "id", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("ART_MESH", "labelColor", HistoryChange.Operation.SET, CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertMapped("PART", "visible", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_PROPERTIES);
        assertMapped("PART", "locked", HistoryChange.Operation.SET, CubismOperation.UPDATE_PART_PROPERTIES);
        assertMapped("GLUE", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "id", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "visible", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("GLUE", "locked", HistoryChange.Operation.SET, CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertMapped("WARP_DEFORMER", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER",
                "multiplyColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "WARP_DEFORMER",
                "screenColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER", "name", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "multiplyColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "screenColor",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        // PR #1046 properties
        assertMapped(
                "WARP_DEFORMER",
                "autoYureConfig",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_AUTO_YURE_BINDING);
        assertMapped("AUTO_YURE", "config", HistoryChange.Operation.SET, CubismOperation.UPDATE_AUTO_YURE_BINDING);
        assertMapped(
                "WARP_DEFORMER",
                "originalShape",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "ROTATION_DEFORMER",
                "originalShape",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "DEFORMER", "originalShape", HistoryChange.Operation.SET, CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "AUTO_FACE_DEFORMER",
                "sliderValue",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertMapped(
                "MORPH_TARGET", "keyValue", HistoryChange.Operation.SET, CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM);
        assertMapped(
                "MORPH_TARGET",
                "baseParameterMap",
                HistoryChange.Operation.SET,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertMapped(
                "FORM_ANIMATION", "frame", HistoryChange.Operation.SET, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertMapped(
                "FORM_ANIMATION", "frames", HistoryChange.Operation.SET, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertMapped(
                "TEXTURE_ATLAS", "atlasLayout", HistoryChange.Operation.SET, CubismOperation.UPDATE_MODEL_TEXTURES);
    }

    private static void assertMapped(
            final String targetType,
            final String property,
            final HistoryChange.Operation op,
            final CubismOperation expected) {
        final Optional<String> before = op == HistoryChange.Operation.MOVE ? Optional.empty() : Optional.of("before");
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-1"), Optional.of("Name"))),
                List.of(new HistoryChange(
                        op,
                        Optional.of(0),
                        Optional.of(property),
                        before,
                        Optional.of("after"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(expected, resolution.operation(), targetType + "." + property);
        assertEquals(Optional.of("id-1"), resolution.subjectId(), targetType + "." + property);
    }
}
