package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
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

    private static final Set<String> EXPECTED_UNMAPPED_OPERATION_PAIRS = Set.of(
            "ART_MESH.name",
            "ART_MESH.id",
            "ART_MESH.labelColor",
            "ART_PATH.divNum",
            "ART_PATH.lineAlgorithm",
            "ART_PATH.lineAlignment",
            "ART_PATH.closed",
            "ART_PATH.invertClippingMask",
            "ART_PATH_BRUSH.name",
            "ART_PATH_BRUSH.drawingCurveType",
            "ART_PATH_BRUSH.widthCoefficient",
            "ALIAS.name",
            "ALIAS.visible",
            "ALIAS.locked",
            "ALIAS.referenceObjectGuid",
            "ALIAS.useOffscreen",
            "ALIAS.invertClippingMask",
            "ALIAS.colorComposition",
            "ALIAS.alphaComposition",
            "SCENE.name",
            "SCENE.tag",
            "SCENE.lockMarker",
            "SCENE.lockOnionSkinMarker",
            "SCENE.defaultParameterCurveType",
            "SCENE.defaultPartCurveType",
            "SCENE.fixAspect",
            "SCENE.targetVersion",
            "SCENE.exportMotionFile",
            "SCENE.selectStartFrame",
            "SCENE.selectEndFrame",
            "SCENE.selectStartRow",
            "SCENE.selectEndRow",
            "SCENE.absoluteRangeStart",
            "SCENE.absoluteRangeEnd",
            "SCENE.selectedTrack",
            "SCENE.dragOn",
            "SCENE.currentFramePos",
            "SCENE.previousFramePos",
            "TRACK.name",
            "TRACK.start",
            "TRACK.internalOffset",
            "TRACK.duration",
            "TRACK.editable",
            "TRACK.visible",
            "TRACK.mute",
            "TRACK.guide",
            "TRACK.formAnimation",
            "PART.visible",
            "PART.locked",
            "GLUE.name",
            "GLUE.id",
            "GLUE.visible",
            "GLUE.locked",
            "WARP_DEFORMER.name",
            "WARP_DEFORMER.multiplyColor",
            "WARP_DEFORMER.screenColor",
            "ROTATION_DEFORMER.name",
            "ROTATION_DEFORMER.multiplyColor",
            "ROTATION_DEFORMER.screenColor",
            "WARP_DEFORMER.autoYureConfig",
            "WARP_DEFORMER.originalShape",
            "ROTATION_DEFORMER.originalShape",
            "DEFORMER.originalShape",
            "MORPH_TARGET.keyValue",
            "MORPH_TARGET.baseParameterMap",
            "FORM_ANIMATION.frame",
            "FORM_ANIMATION.frames",
            "TEXTURE_ATLAS.atlasLayout",
            "AUTO_FACE_DEFORMER.sliderValue",
            "AUTO_YURE.config",
            "DOCUMENT.genericUndo");

    @Test
    void everyCatalogedScalarPropertyIsAllowlistedInPropertyUndoDecoderAndBoundedCollectionsStayExcluded() {
        final Set<String> allowlisted = PropertyUndoDecoder.allowlistedProperties();

        for (final SemanticHistoryOperationCatalog.Descriptor descriptor :
                SemanticHistoryOperationCatalog.coreDescriptors()) {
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
    void semanticCatalogAggregatesCoreAndDomainJsonAndMatchesSharedHistoryVocabulary() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        final Set<String> catalogTargets = SemanticHistoryOperationCatalog.targetTypes();
        final Set<String> catalogProperties = SemanticHistoryOperationCatalog.properties();
        assertTrue(
                catalogTargets.contains("PHYSICS_SETTINGS"),
                "SemanticHistoryOperationCatalog.targetTypes() must aggregate editor-history-domains.json");
        assertTrue(
                catalogProperties.contains("rotate3d"),
                "SemanticHistoryOperationCatalog.properties() must aggregate editor-history-domains.json");

        for (final String targetType : catalogTargets) {
            assertTrue(
                    vocabulary.target(targetType).isPresent(),
                    "Catalog target type missing from HistoryVocabulary: " + targetType);
        }
        for (final String property : catalogProperties) {
            assertTrue(
                    vocabulary.property(property).isPresent(),
                    "Catalog property missing from HistoryVocabulary: " + property);
        }
        for (final NativeHistoryDomainCatalog.TargetRule rule :
                NativeHistoryDomainCatalog.instance().targets()) {
            assertTrue(
                    vocabulary.target(rule.targetType()).isPresent(),
                    "editor-history-domains.json target missing from HistoryVocabulary: " + rule.targetType());
            assertTrue(
                    vocabulary.property(rule.defaultProperty()).isPresent(),
                    "editor-history-domains.json defaultProperty missing from HistoryVocabulary: "
                            + rule.defaultProperty());
        }
        for (final NativeHistoryDomainCatalog.PropertyRule rule :
                NativeHistoryDomainCatalog.instance().properties()) {
            assertTrue(
                    vocabulary.target(rule.targetType()).isPresent(),
                    "editor-history-domains.json property target missing from HistoryVocabulary: " + rule.targetType());
            assertTrue(
                    vocabulary.property(rule.property()).isPresent(),
                    "editor-history-domains.json property missing from HistoryVocabulary: " + rule.property());
        }
    }

    @Test
    void addRemoveAndGenericDecodersMatchSharedHistoryVocabulary() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        final Set<String> addRemoveTargets = new LinkedHashSet<>();
        addRemoveTargets.addAll(AddOrRemoveDecoder.declaredTargetTypes());
        addRemoveTargets.addAll(BrushAndExtensionUndoDecoder.declaredTargetTypes());
        addRemoveTargets.addAll(ParamCtrlElementUndoDecoder.declaredTargetTypes());
        for (final String targetType : addRemoveTargets) {
            assertTrue(
                    vocabulary.target(targetType).isPresent(),
                    "Add/Remove decoder target missing from HistoryVocabulary: " + targetType);
        }

        final Set<String> diagnosticCodes = new LinkedHashSet<>();
        diagnosticCodes.addAll(AddOrRemoveDecoder.declaredDiagnosticCodes());
        diagnosticCodes.addAll(BrushAndExtensionUndoDecoder.declaredDiagnosticCodes());
        diagnosticCodes.addAll(ParamCtrlElementUndoDecoder.declaredDiagnosticCodes());
        diagnosticCodes.addAll(GenericUndoableDecoder.declaredDiagnosticCodes());
        diagnosticCodes.add("history.detail.morph-target-shape-invalid");
        for (final String code : diagnosticCodes) {
            assertTrue(
                    vocabulary.degradation(code).isPresent(),
                    "Decoder diagnostic code missing from HistoryVocabulary: " + code);
        }
    }

    @Test
    void swingDecodersAndEditorSwingHistoryDomainsMatchSharedHistoryVocabulary() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        for (final String targetType : SwingUndoDecoderRegistry.declaredTier2TargetTypes()) {
            assertTrue(
                    vocabulary.target(targetType).isPresent(),
                    "Swing Tier-2 target missing from HistoryVocabulary: " + targetType);
        }
        for (final String property : SwingUndoDecoderRegistry.declaredTier2Properties()) {
            assertTrue(
                    vocabulary.property(property).isPresent(),
                    "Swing Tier-2 property missing from HistoryVocabulary: " + property);
        }
        for (final String code : SwingUndoDecoderRegistry.declaredDiagnosticCodes()) {
            assertTrue(
                    vocabulary.degradation(code).isPresent(),
                    "Swing diagnostic code missing from HistoryVocabulary: " + code);
        }

        final Set<String> swingDomains = new LinkedHashSet<>();
        swingDomains.add(SwingUndoDomainClassifier.UNKNOWN_DOMAIN);
        swingDomains.add(SwingUndoDomainClassifier.COMPOUND_DOMAIN);
        swingDomains.add(SwingUndoDomainClassifier.BRIDGE_DOMAIN);

        final Path swingJson = Path.of("../compatibility/cubism/verification-src/editor-swing-history.json");
        assertTrue(
                Files.isRegularFile(swingJson), "Missing editor-swing-history.json at " + swingJson.toAbsolutePath());
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(swingJson));
        for (final JsonNode selector : root.path("selectors")) {
            final String alias = selector.path("base").path("alias").asText("");
            if (!alias.isEmpty()) {
                final String domain = SwingUndoDomainClassifier.domainForAlias(alias);
                if (domain != null) {
                    swingDomains.add(domain);
                }
            }
        }
        assertEquals(15, swingDomains.size(), "Expected all 15 SWING.* domains from editor-swing-history.json");
        for (final String domain : swingDomains) {
            assertTrue(
                    vocabulary.target(domain).isPresent(),
                    "SWING Tier-1 domain target missing from HistoryVocabulary: " + domain);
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
        for (final SemanticHistoryOperationCatalog.Descriptor descriptor :
                SemanticHistoryOperationCatalog.descriptors()) {
            final String key = descriptor.targetType() + "." + descriptor.property();
            final HistoryChange.Operation changeOp = "translation".equals(descriptor.property())
                    ? HistoryChange.Operation.MOVE
                    : HistoryChange.Operation.SET;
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
            if (EXPECTED_UNMAPPED_OPERATION_PAIRS.contains(key)) {
                assertEquals(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        resolution.operation(),
                        "Expected conservative generic fallback for " + key);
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
