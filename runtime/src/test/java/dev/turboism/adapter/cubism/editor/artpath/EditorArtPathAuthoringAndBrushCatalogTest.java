package dev.turboism.adapter.cubism.editor.artpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorArtPathAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformWriter;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathKeyformSelectorContract;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Unit tests for ArtPath stored authoring reads, CAS batch keyform writes, and brush catalog reads. */
final class EditorArtPathAuthoringAndBrushCatalogTest {
    private static final String M = "cubism.editor-model.";
    private static final String H = "cubism.editor-history.semantic.";
    private static final ArtPathId ID = new ArtPathId("ArtPathHair");

    @Test
    void authoringReadDecodesDetachedSnapshotAndPreservesPointAttributes() {
        final FakeArtPathSource source = new FakeArtPathSource();
        final VerifiedMemberResolver resolver = authoringResolver(true, true);
        final ArtPathAuthoringSnapshot snapshot = EditorHostThread.dispatch(
                "read ArtPath authoring snapshot",
                () -> new EditorArtPathAuthoringReadAccess(resolver).read(ID, source));

        assertEquals(ID, snapshot.artPathId());
        assertEquals("art-path-source-guid", snapshot.sourceGuid());
        assertTrue(snapshot.closed());
        assertEquals(Optional.of("brush-guid-1"), snapshot.brushGuid());
        assertEquals(Optional.of("CUBIC"), snapshot.curveType());
        assertEquals(1, snapshot.axes().size());
        assertEquals(List.of(-1.0F, 0.0F, 1.0F), snapshot.axes().get(0).keys());
        assertEquals(3, snapshot.cells().size());
        assertEquals(4, snapshot.forms().size());
        assertEquals(1, snapshot.morphKeys().size());
        assertEquals("morph-1", snapshot.morphKeys().get(0).formGuid());

        final ArtPathAuthoringSnapshot.Form editedForm = snapshot.forms().stream()
                .filter(f -> f.formGuid().equals("f-pos"))
                .findFirst()
                .orElseThrow();
        assertEquals(502, editedForm.drawOrder());
        assertEquals(Optional.of(0.85F), editedForm.opacity());
        assertEquals(2, editedForm.controlPoints().size());
        final ArtPathPoint firstPoint = editedForm.controlPoints().get(0);
        assertEquals(Optional.of("pt-0"), firstPoint.pointId());
        assertEquals(new Point2(10.0F, 20.0F), firstPoint.position());
        assertEquals(2.5F, firstPoint.width());
        assertEquals(0.75F, firstPoint.opacity());
        assertEquals(new Color(0.2F, 0.4F, 0.6F, 0.9F), firstPoint.color());
        assertTrue(firstPoint.corner());

        // Mutating the native source does not affect the detached snapshot.
        source.forms.get(2).positions.get(0).curvePosition.point.x = 999.0F;
        source.forms.get(2).drawOrder = 999;
        assertEquals(new Point2(10.0F, 20.0F), editedForm.controlPoints().get(0).position());
        assertEquals(502, editedForm.drawOrder());
    }

    @Test
    void authoringReadEnforcesEditorThreadAndFailsClosedWithoutMappings() {
        final FakeArtPathSource source = new FakeArtPathSource();
        final VerifiedMemberResolver fullResolver = authoringResolver(true, true);
        assertThrows(
                IllegalStateException.class, () -> new EditorArtPathAuthoringReadAccess(fullResolver).read(ID, source));

        final VerifiedMemberResolver emptyResolver = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.read"),
                List.of(method(M + "id.value", FakeId.class, "value")),
                FakeArtPathSource.class.getClassLoader());
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorHostThread.dispatch(
                        "fail-closed read",
                        () -> new EditorArtPathAuthoringReadAccess(emptyResolver).read(ID, source)));
    }

    @Test
    void batchKeyformWriteUpdatesMultipleFormsInOneEnvelopeAndRejectsDefaultSharedAndStaleTargets() {
        final FakeArtPathSource source = new FakeArtPathSource();
        final VerifiedMemberResolver resolver = authoringResolver(true, true);
        final AtomicInteger writeCalls = new AtomicInteger();
        final EditorKeyformWriter writer = (form, prop, label, mutation, applied, comp, restored) -> {
            writeCalls.incrementAndGet();
            mutation.run();
            assertTrue(applied.getAsBoolean(), "expected applied check to hold");
        };

        final ArtPathAuthoringSnapshot before = EditorHostThread.dispatch(
                "read before", () -> new EditorArtPathAuthoringReadAccess(resolver).read(ID, source));

        final List<ArtPathPoint> newPosPoints = List.of(
                new ArtPathPoint(
                        Optional.empty(),
                        new Point2(30.0F, 40.0F),
                        4.0F,
                        0.5F,
                        new Color(1.0F, 0.0F, 0.0F, 1.0F),
                        false),
                new ArtPathPoint(
                        Optional.empty(),
                        new Point2(50.0F, 60.0F),
                        1.5F,
                        0.9F,
                        new Color(0.0F, 1.0F, 0.0F, 0.8F),
                        true));

        // Batch edit targeting non-default f-pos and f-neg succeeds in one writer invocation.
        EditorArtPathKeyformAccess.writeValues(
                resolver,
                ID,
                () -> source,
                before,
                List.of(
                        new ArtPathKeyformValues(
                                List.of(new Coordinate("param-x", 1.0F)),
                                "f-pos",
                                Optional.of(newPosPoints),
                                Optional.of(720),
                                Optional.of(0.6F)),
                        new ArtPathKeyformValues(
                                List.of(new Coordinate("param-x", -1.0F)),
                                "f-neg",
                                Optional.empty(),
                                Optional.of(320),
                                Optional.empty())),
                () -> {},
                writer);

        assertEquals(1, writeCalls.get());
        final ArtPathAuthoringSnapshot after = EditorHostThread.dispatch(
                "read after", () -> new EditorArtPathAuthoringReadAccess(resolver).read(ID, source));
        final var posForm = after.forms().stream()
                .filter(f -> f.formGuid().equals("f-pos"))
                .findFirst()
                .orElseThrow();
        assertEquals(720, posForm.drawOrder());
        assertEquals(Optional.of(0.6F), posForm.opacity());
        assertEquals(new Point2(30.0F, 40.0F), posForm.controlPoints().get(0).position());
        assertEquals(4.0F, posForm.controlPoints().get(0).width());
        assertEquals(Optional.of("pt-0"), posForm.controlPoints().get(0).pointId());
        assertEquals(
                320,
                after.forms().stream()
                        .filter(f -> f.formGuid().equals("f-neg"))
                        .findFirst()
                        .orElseThrow()
                        .drawOrder());

        // Stale snapshot rejected before mutation.
        assertThrows(
                IllegalStateException.class,
                () -> EditorArtPathKeyformAccess.writeValues(
                        resolver,
                        ID,
                        () -> source,
                        before,
                        List.of(new ArtPathKeyformValues(
                                List.of(new Coordinate("param-x", -1.0F)),
                                "f-neg",
                                Optional.empty(),
                                Optional.of(333),
                                Optional.empty())),
                        () -> {},
                        writer));

        // Default form rejected with UnsupportedOperationException.
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorArtPathKeyformAccess.writeValues(
                        resolver,
                        ID,
                        () -> source,
                        after,
                        List.of(new ArtPathKeyformValues(
                                List.of(new Coordinate("param-x", 0.0F)),
                                "f-def",
                                Optional.empty(),
                                Optional.of(400),
                                Optional.empty())),
                        () -> {},
                        writer));

        // Single-form live handle works for non-default and rejects default.
        final ArtPathKeyform defaultHandle = EditorArtPathKeyformAccess.open(
                resolver, ID, () -> source, List.of(new Coordinate("param-x", 0.0F)), () -> {}, writer);
        assertTrue(defaultHandle.defaultKeyform());
        assertThrows(UnsupportedOperationException.class, () -> defaultHandle.setDrawOrder(400));

        final ArtPathKeyform nonDefaultHandle = EditorArtPathKeyformAccess.open(
                resolver, ID, () -> source, List.of(new Coordinate("param-x", -1.0F)), () -> {}, writer);
        assertFalse(nonDefaultHandle.defaultKeyform());
        nonDefaultHandle.setOpacity(0.45F);
        assertEquals(Optional.of(0.45F), nonDefaultHandle.snapshot().opacity());

        // Shared/aliased form rejected with IllegalArgumentException.
        source.grid.cellsForGuid.put("f-pos", List.of(source.cellNeg, source.cellPos));
        source.grid.cellsForGuid.put("f-neg", List.of());
        final ArtPathAuthoringSnapshot aliased = EditorHostThread.dispatch(
                "read aliased", () -> new EditorArtPathAuthoringReadAccess(resolver).read(ID, source));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorArtPathKeyformAccess.writeValues(
                        resolver,
                        ID,
                        () -> source,
                        aliased,
                        List.of(new ArtPathKeyformValues(
                                List.of(new Coordinate("param-x", 1.0F)),
                                "f-pos",
                                Optional.empty(),
                                Optional.of(750),
                                Optional.empty())),
                        () -> {},
                        writer));
        assertNotEquals(750, source.forms.get(2).drawOrder);
    }

    @Test
    void brushCatalogReadsVerifiedPresetsAndFailsClosedWithoutCapability() {
        final FakeModelSource modelSource = new FakeModelSource();
        final VerifiedMemberResolver resolver = brushCatalogResolver();
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (identity, model) -> {}, null);
        final List<ArtPathBrushPreset> presets =
                EditorHostThread.dispatch("read brush catalog", () -> core.artPathBrushes(modelSource));

        assertEquals(2, presets.size());
        assertEquals("brush-guid-1", presets.get(0).guid());
        assertEquals("Ink Pen", presets.get(0).name());
        assertEquals(Optional.of("BrushInk"), presets.get(0).id());
        assertEquals(Optional.of("CUBIC"), presets.get(0).drawingCurveType());
        assertEquals(1.5F, presets.get(0).widthCoefficient());
        assertEquals("brush-guid-2", presets.get(1).guid());
        assertEquals("Soft Hair", presets.get(1).name());

        final VerifiedMemberResolver pre51 = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.read"),
                List.of(method(M + "id.value", FakeId.class, "value")),
                FakeModelSource.class.getClassLoader());
        final EditorObjectReadCore pre51Core = new EditorObjectReadCore(pre51, (identity, model) -> {}, null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorHostThread.dispatch("fail-closed brush read", () -> pre51Core.artPathBrushes(modelSource)));
    }

    @Test
    void keyformMultiplyAndScreenColorReadAndWriteSingleAndBatch() {
        final FakeArtPathSource source = new FakeArtPathSource();
        final VerifiedMemberResolver resolver = authoringResolverWithColors();
        final AtomicInteger writeCalls = new AtomicInteger();
        final EditorKeyformWriter writer = (form, prop, label, mutation, applied, comp, restored) -> {
            writeCalls.incrementAndGet();
            mutation.run();
            assertTrue(applied.getAsBoolean(), "expected applied check to hold");
        };

        final ArtPathAuthoringSnapshot before = EditorHostThread.dispatch(
                "read before colors", () -> new EditorArtPathAuthoringReadAccess(resolver).read(ID, source));
        final ArtPathAuthoringSnapshot.Form beforePos = before.forms().stream()
                .filter(f -> f.formGuid().equals("f-pos"))
                .findFirst()
                .orElseThrow();
        assertEquals(Optional.of(new Color(1.0F, 1.0F, 1.0F, 1.0F)), beforePos.multiplyColor());
        assertEquals(Optional.of(new Color(0.0F, 0.0F, 0.0F, 1.0F)), beforePos.screenColor());

        final Color newMultiply = new Color(0.8F, 0.6F, 0.4F, 1.0F);
        final Color newScreen = new Color(0.1F, 0.2F, 0.3F, 1.0F);
        EditorArtPathKeyformAccess.writeValues(
                resolver,
                ID,
                () -> source,
                before,
                List.of(new ArtPathKeyformValues(
                        List.of(new Coordinate("param-x", 1.0F)),
                        "f-pos",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(newMultiply),
                        Optional.of(newScreen))),
                () -> {},
                writer);
        assertEquals(1, writeCalls.get());

        final ArtPathAuthoringSnapshot afterBatch = EditorHostThread.dispatch(
                "read after batch colors", () -> new EditorArtPathAuthoringReadAccess(resolver).read(ID, source));
        final ArtPathAuthoringSnapshot.Form afterPos = afterBatch.forms().stream()
                .filter(f -> f.formGuid().equals("f-pos"))
                .findFirst()
                .orElseThrow();
        assertEquals(Optional.of(newMultiply), afterPos.multiplyColor());
        assertEquals(Optional.of(newScreen), afterPos.screenColor());

        // Single-keyform handle mutates non-default form and rejects default form.
        final ArtPathKeyform defaultHandle = EditorArtPathKeyformAccess.open(
                resolver, ID, () -> source, List.of(new Coordinate("param-x", 0.0F)), () -> {}, writer);
        assertThrows(UnsupportedOperationException.class, () -> defaultHandle.setMultiplyColor(newMultiply));
        assertThrows(UnsupportedOperationException.class, () -> defaultHandle.setScreenColor(newScreen));

        final ArtPathKeyform negHandle = EditorArtPathKeyformAccess.open(
                resolver, ID, () -> source, List.of(new Coordinate("param-x", -1.0F)), () -> {}, writer);
        final Color negMultiply = new Color(0.25F, 0.5F, 0.75F, 1.0F);
        final Color negScreen = new Color(0.3F, 0.2F, 0.1F, 1.0F);
        negHandle.setMultiplyColor(negMultiply);
        negHandle.setScreenColor(negScreen);
        assertEquals(Optional.of(negMultiply), negHandle.snapshot().multiplyColor());
        assertEquals(Optional.of(negScreen), negHandle.snapshot().screenColor());
    }

    @Test
    void authoringReadDegradesMissingOptionalColorsAndRejectsDuplicateOrForeignGridBindings() {
        final FakeArtPathSource source = new FakeArtPathSource();
        final VerifiedMemberResolver withoutColors = authoringResolver(false, false);
        final ArtPathAuthoringSnapshot snapshot = EditorHostThread.dispatch(
                "read without optional colors",
                () -> new EditorArtPathAuthoringReadAccess(withoutColors).read(ID, source));
        assertTrue(snapshot.forms().stream().allMatch(f -> f.opacity().isEmpty()));
        assertTrue(snapshot.forms().stream().allMatch(f -> f.multiplyColor().isEmpty()));
        assertTrue(snapshot.forms().stream().allMatch(f -> f.screenColor().isEmpty()));

        final FakeArtPathSource duplicate = new FakeArtPathSource();
        duplicate.grid.bindings.add(duplicate.grid.bindings.get(0));
        final IllegalStateException duplicateFailure = assertThrows(
                IllegalStateException.class,
                () -> EditorHostThread.dispatch(
                        "duplicate binding",
                        () -> new EditorArtPathAuthoringReadAccess(withoutColors).read(ID, duplicate)));
        assertEquals("duplicate native grid binding", duplicateFailure.getMessage());

        final FakeArtPathSource foreign = new FakeArtPathSource();
        final FakeBinding foreignBinding =
                new FakeBinding(foreign.grid.bindings.get(0).parameter, "ParamForeign", List.of(-1.0F, 0.0F, 1.0F));
        foreign.grid.cellsForGuid.put(
                "f-pos",
                List.of(new FakeKeyformOnGrid(new FakeAccessKey(List.of(new FakeKeyOnParam(foreignBinding, 1.0F))))));
        final IllegalStateException foreignFailure = assertThrows(
                IllegalStateException.class,
                () -> EditorHostThread.dispatch(
                        "foreign binding",
                        () -> new EditorArtPathAuthoringReadAccess(withoutColors).read(ID, foreign)));
        assertEquals("cell refers to a foreign grid binding", foreignFailure.getMessage());
    }

    private static VerifiedMemberResolver authoringResolverWithColors() {
        final var selectors = new ArrayList<StaticSelector>();
        selectors.add(method(M + "art-mesh-source.guid", FakeArtPathSource.class, "guid"));
        selectors.add(method(M + "guid.value", FakeGuid.class, "value"));
        selectors.add(method(M + "id.value", FakeId.class, "value"));
        selectors.add(method(M + "form-guid.value", FakeGuid.class, "value"));
        selectors.add(method(M + "art-path-source.keyforms", FakeArtPathSource.class, "keyforms"));
        selectors.add(method(M + "art-path-source.closed", FakeArtPathSource.class, "closed"));
        selectors.add(method(M + "art-path-source.brush-guid", FakeArtPathSource.class, "brushGuid"));
        selectors.add(method(M + "art-path-source.line-algorithm", FakeArtPathSource.class, "lineAlgorithm"));
        selectors.add(type(M + "art-path-form.class", FakeForm.class));
        selectors.add(method(M + "art-path-form.positions", FakeForm.class, "positions"));
        selectors.add(type(M + "art-path-point.class", FakePoint.class));
        selectors.add(method(M + "art-path-point.id", FakePoint.class, "id"));
        selectors.add(method(M + "art-path-point.curve-position", FakePoint.class, "curvePosition"));
        selectors.add(method(M + "art-path-point.width", FakePoint.class, "width"));
        selectors.add(method(M + "art-path-point.opacity", FakePoint.class, "opacity"));
        selectors.add(method(M + "art-path-point.color", FakePoint.class, "color"));
        selectors.add(method(M + "art-path-point.corner", FakePoint.class, "corner"));
        selectors.add(method(M + "spline-curve-point.point", FakeCurvePoint.class, "point"));
        selectors.add(method(M + "vector.x", FakeVector.class, "x"));
        selectors.add(method(M + "vector.y", FakeVector.class, "y"));
        selectors.add(method(M + "float-color.red", FakeColor.class, "red"));
        selectors.add(method(M + "float-color.green", FakeColor.class, "green"));
        selectors.add(method(M + "float-color.blue", FakeColor.class, "blue"));
        selectors.add(method(M + "float-color.alpha", FakeColor.class, "alpha"));
        selectors.add(StaticSelector.constructor(
                M + "float-color.create",
                FakeColor.class.getName().replace('.', '/'),
                MethodType.methodType(void.class, float.class, float.class, float.class, float.class)
                        .toMethodDescriptorString(),
                1));
        selectors.add(method(M + "float-color.set-red", FakeColor.class, "setRed", float.class));
        selectors.add(method(M + "float-color.set-green", FakeColor.class, "setGreen", float.class));
        selectors.add(method(M + "float-color.set-blue", FakeColor.class, "setBlue", float.class));
        selectors.add(method(M + "float-color.set-alpha", FakeColor.class, "setAlpha", float.class));
        selectors.add(method(M + "drawable-form.draw-order", FakeForm.class, "drawOrder"));
        selectors.add(method(M + "drawable-form.opacity", FakeForm.class, "opacity"));
        selectors.add(method(M + "drawable-form.multiply-color", FakeForm.class, "multiplyColor"));
        selectors.add(method(M + "drawable-form.screen-color", FakeForm.class, "screenColor"));
        selectors.add(method(M + "drawable-form.set-draw-order", FakeForm.class, "setDrawOrder", int.class));
        selectors.add(method(M + "drawable-form.set-opacity", FakeForm.class, "setOpacity", float.class));
        selectors.add(method(M + "drawable-form.set-multiply-color", FakeForm.class, "setMultiplyColor", Object.class));
        selectors.add(method(M + "drawable-form.set-screen-color", FakeForm.class, "setScreenColor", Object.class));
        selectors.add(method(M + "parameter-controllable.keyform-grid", FakeArtPathSource.class, "grid"));
        selectors.add(method(M + "keyform-grid.bindings", FakeGrid.class, "bindings"));
        selectors.add(method(M + "keyform-binding.keys", FakeBinding.class, "keys"));
        selectors.add(method(M + "keyform-binding.parameter-guid", FakeBinding.class, "parameterGuid"));
        selectors.add(method(M + "keyform-binding.parameter-id", FakeBinding.class, "parameterId"));
        selectors.add(method(M + "parameter-source.minimum", FakeParameter.class, "minimum"));
        selectors.add(method(M + "parameter-source.default", FakeParameter.class, "defaultValue"));
        selectors.add(method(M + "parameter-source.maximum", FakeParameter.class, "maximum"));
        selectors.add(method(H + "keyform-binding.parameter", FakeBinding.class, "parameter"));
        selectors.add(method(H + "form.guid", FakeForm.class, "guid"));
        selectors.add(method(H + "keyform-grid.forms-for-guid", FakeGrid.class, "formsForGuid", Object.class));
        selectors.add(method(H + "keyform-on-grid.access-key", FakeKeyformOnGrid.class, "accessKey"));
        selectors.add(method(H + "keyform-access-key.coordinates", FakeAccessKey.class, "coordinates"));
        selectors.add(method(H + "key-on-parameter.binding", FakeKeyOnParam.class, "binding"));
        selectors.add(method(H + "key-on-parameter.value", FakeKeyOnParam.class, "value"));
        selectors.add(method(M + "parameter-controllable.morph-target-set", FakeArtPathSource.class, "morphTargetSet"));
        selectors.add(method(M + "morph-target-set.morph-targets", FakeMorphTargetSet.class, "morphTargets"));
        selectors.add(method(M + "morph-target.key-value", FakeMorphTarget.class, "keyValue"));
        selectors.add(method(M + "morph-target.keyform-guid", FakeMorphTarget.class, "keyformGuid"));
        selectors.add(method(M + "morph-target.parameter-guid", FakeMorphTarget.class, "parameterGuid"));
        selectors.add(method(M + "art-path-form.set-positions", FakeForm.class, "setPositions", Object.class));
        selectors.add(StaticSelector.constructor(
                M + "art-path-point.create",
                FakePoint.class.getName().replace('.', '/'),
                MethodType.methodType(void.class).toMethodDescriptorString(),
                1));
        selectors.add(method(M + "art-path-point.set-width", FakePoint.class, "setWidth", float.class));
        selectors.add(method(M + "art-path-point.set-opacity", FakePoint.class, "setOpacity", float.class));
        selectors.add(method(M + "art-path-point.set-corner", FakePoint.class, "setCorner", boolean.class));
        selectors.add(method(M + "spline-curve-point.set-point", FakeCurvePoint.class, "setPoint", Object.class));
        selectors.add(StaticSelector.constructor(
                M + "vector.create",
                FakeVector.class.getName().replace('.', '/'),
                MethodType.methodType(void.class, float.class, float.class).toMethodDescriptorString(),
                1));
        selectors.add(StaticSelector.constructor(
                M + "c-array-list.create",
                FakeList.class.getName().replace('.', '/'),
                MethodType.methodType(void.class).toMethodDescriptorString(),
                1));
        selectors.add(method(M + "c-array-list.add", FakeList.class, "addItem", Object.class));
        selectors.add(method(M + "parameter-controllable-source.handler", FakeArtPathSource.class, "handler"));
        selectors.add(
                method(M + "parameter-controllable-handler.create-undo-for-keyform-edit", FakeStub.class, "noop"));
        selectors.add(method(M + "undo.add", FakeStub.class, "noop"));
        selectors.add(method(M + "undo.add-listener", FakeStub.class, "noop"));
        selectors.add(type(M + "undo-listener.class", FakeStub.class));
        selectors.add(method(M + "model-source.update-instances", FakeStub.class, "noop"));
        selectors.add(method(M + "app-controller.instance", FakeStub.class, "noop"));
        selectors.add(method(M + "app-controller.complete-pack", FakeStub.class, "noop"));
        selectors.add(method(M + "complete-pack.update-part-palette", FakeStub.class, "noop"));
        selectors.add(method(M + "complete-pack.update-deformer-palette", FakeStub.class, "noop"));
        selectors.add(method(M + "complete-pack.repaint-canvas", FakeStub.class, "noop"));
        final Set<String> caps = new HashSet<>(EditorArtPathAuthoringReadSelectorContract.CAPABILITY_IDS);
        caps.add(EditorArtPathKeyformSelectorContract.CAPABILITY_ID);
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                caps,
                selectors,
                FakeArtPathSource.class.getClassLoader());
    }

    private static VerifiedMemberResolver authoringResolver(final boolean includeOpacity, final boolean includeWrite) {
        final var selectors = new ArrayList<StaticSelector>();
        selectors.add(method(M + "art-mesh-source.guid", FakeArtPathSource.class, "guid"));
        selectors.add(method(M + "guid.value", FakeGuid.class, "value"));
        selectors.add(method(M + "id.value", FakeId.class, "value"));
        selectors.add(method(M + "form-guid.value", FakeGuid.class, "value"));
        selectors.add(method(M + "art-path-source.keyforms", FakeArtPathSource.class, "keyforms"));
        selectors.add(method(M + "art-path-source.closed", FakeArtPathSource.class, "closed"));
        selectors.add(method(M + "art-path-source.brush-guid", FakeArtPathSource.class, "brushGuid"));
        selectors.add(method(M + "art-path-source.line-algorithm", FakeArtPathSource.class, "lineAlgorithm"));
        selectors.add(type(M + "art-path-form.class", FakeForm.class));
        selectors.add(method(M + "art-path-form.positions", FakeForm.class, "positions"));
        selectors.add(type(M + "art-path-point.class", FakePoint.class));
        selectors.add(method(M + "art-path-point.id", FakePoint.class, "id"));
        selectors.add(method(M + "art-path-point.curve-position", FakePoint.class, "curvePosition"));
        selectors.add(method(M + "art-path-point.width", FakePoint.class, "width"));
        selectors.add(method(M + "art-path-point.opacity", FakePoint.class, "opacity"));
        selectors.add(method(M + "art-path-point.color", FakePoint.class, "color"));
        selectors.add(method(M + "art-path-point.corner", FakePoint.class, "corner"));
        selectors.add(method(M + "spline-curve-point.point", FakeCurvePoint.class, "point"));
        selectors.add(method(M + "vector.x", FakeVector.class, "x"));
        selectors.add(method(M + "vector.y", FakeVector.class, "y"));
        selectors.add(method(M + "float-color.red", FakeColor.class, "red"));
        selectors.add(method(M + "float-color.green", FakeColor.class, "green"));
        selectors.add(method(M + "float-color.blue", FakeColor.class, "blue"));
        selectors.add(method(M + "float-color.alpha", FakeColor.class, "alpha"));
        selectors.add(method(M + "drawable-form.draw-order", FakeForm.class, "drawOrder"));
        selectors.add(method(M + "parameter-controllable.keyform-grid", FakeArtPathSource.class, "grid"));
        selectors.add(method(M + "keyform-grid.bindings", FakeGrid.class, "bindings"));
        selectors.add(method(M + "keyform-binding.keys", FakeBinding.class, "keys"));
        selectors.add(method(M + "keyform-binding.parameter-guid", FakeBinding.class, "parameterGuid"));
        selectors.add(method(M + "keyform-binding.parameter-id", FakeBinding.class, "parameterId"));
        selectors.add(method(M + "parameter-source.minimum", FakeParameter.class, "minimum"));
        selectors.add(method(M + "parameter-source.default", FakeParameter.class, "defaultValue"));
        selectors.add(method(M + "parameter-source.maximum", FakeParameter.class, "maximum"));
        selectors.add(method(H + "keyform-binding.parameter", FakeBinding.class, "parameter"));
        selectors.add(method(H + "form.guid", FakeForm.class, "guid"));
        selectors.add(method(H + "keyform-grid.forms-for-guid", FakeGrid.class, "formsForGuid", Object.class));
        selectors.add(method(H + "keyform-on-grid.access-key", FakeKeyformOnGrid.class, "accessKey"));
        selectors.add(method(H + "keyform-access-key.coordinates", FakeAccessKey.class, "coordinates"));
        selectors.add(method(H + "key-on-parameter.binding", FakeKeyOnParam.class, "binding"));
        selectors.add(method(H + "key-on-parameter.value", FakeKeyOnParam.class, "value"));
        selectors.add(method(M + "parameter-controllable.morph-target-set", FakeArtPathSource.class, "morphTargetSet"));
        selectors.add(method(M + "morph-target-set.morph-targets", FakeMorphTargetSet.class, "morphTargets"));
        selectors.add(method(M + "morph-target.key-value", FakeMorphTarget.class, "keyValue"));
        selectors.add(method(M + "morph-target.keyform-guid", FakeMorphTarget.class, "keyformGuid"));
        selectors.add(method(M + "morph-target.parameter-guid", FakeMorphTarget.class, "parameterGuid"));
        if (includeOpacity) {
            selectors.add(method(M + "drawable-form.opacity", FakeForm.class, "opacity"));
        }
        if (includeWrite) {
            selectors.add(method(M + "art-path-form.set-positions", FakeForm.class, "setPositions", Object.class));
            selectors.add(StaticSelector.constructor(
                    M + "art-path-point.create",
                    FakePoint.class.getName().replace('.', '/'),
                    MethodType.methodType(void.class).toMethodDescriptorString(),
                    1));
            selectors.add(method(M + "art-path-point.set-width", FakePoint.class, "setWidth", float.class));
            selectors.add(method(M + "art-path-point.set-opacity", FakePoint.class, "setOpacity", float.class));
            selectors.add(method(M + "art-path-point.set-corner", FakePoint.class, "setCorner", boolean.class));
            selectors.add(method(M + "spline-curve-point.set-point", FakeCurvePoint.class, "setPoint", Object.class));
            selectors.add(StaticSelector.constructor(
                    M + "vector.create",
                    FakeVector.class.getName().replace('.', '/'),
                    MethodType.methodType(void.class, float.class, float.class).toMethodDescriptorString(),
                    1));
            selectors.add(method(M + "float-color.set-red", FakeColor.class, "setRed", float.class));
            selectors.add(method(M + "float-color.set-green", FakeColor.class, "setGreen", float.class));
            selectors.add(method(M + "float-color.set-blue", FakeColor.class, "setBlue", float.class));
            selectors.add(method(M + "float-color.set-alpha", FakeColor.class, "setAlpha", float.class));
            selectors.add(StaticSelector.constructor(
                    M + "c-array-list.create",
                    FakeList.class.getName().replace('.', '/'),
                    MethodType.methodType(void.class).toMethodDescriptorString(),
                    1));
            selectors.add(method(M + "c-array-list.add", FakeList.class, "addItem", Object.class));
            selectors.add(method(M + "drawable-form.set-draw-order", FakeForm.class, "setDrawOrder", int.class));
            selectors.add(method(M + "drawable-form.set-opacity", FakeForm.class, "setOpacity", float.class));
            selectors.add(method(M + "parameter-controllable-source.handler", FakeArtPathSource.class, "handler"));
            selectors.add(
                    method(M + "parameter-controllable-handler.create-undo-for-keyform-edit", FakeStub.class, "noop"));
            selectors.add(method(M + "undo.add", FakeStub.class, "noop"));
            selectors.add(method(M + "undo.add-listener", FakeStub.class, "noop"));
            selectors.add(type(M + "undo-listener.class", FakeStub.class));
            selectors.add(method(M + "model-source.update-instances", FakeStub.class, "noop"));
            selectors.add(method(M + "app-controller.instance", FakeStub.class, "noop"));
            selectors.add(method(M + "app-controller.complete-pack", FakeStub.class, "noop"));
            selectors.add(method(M + "complete-pack.update-part-palette", FakeStub.class, "noop"));
            selectors.add(method(M + "complete-pack.update-deformer-palette", FakeStub.class, "noop"));
            selectors.add(method(M + "complete-pack.repaint-canvas", FakeStub.class, "noop"));
        }
        final var caps = new HashSet<>(EditorArtPathAuthoringReadSelectorContract.CAPABILITY_IDS);
        if (includeWrite) {
            caps.add(EditorArtPathKeyformSelectorContract.CAPABILITY_ID);
        }
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                caps,
                selectors,
                FakeArtPathSource.class.getClassLoader());
    }

    private static VerifiedMemberResolver brushCatalogResolver() {
        final List<StaticSelector> selectors = List.of(
                method(M + "model-source.art-path-brushes-setting", FakeModelSource.class, "brushSetting"),
                type(M + "art-path-brush-setting.class", FakeBrushSetting.class),
                method(M + "art-path-brush-setting.brushes", FakeBrushSetting.class, "brushes"),
                type(M + "art-path-brush.class", FakeBrush.class),
                method(M + "art-path-brush.guid", FakeBrush.class, "guid"),
                method(M + "art-path-brush.name", FakeBrush.class, "name"),
                method(M + "art-path-brush.id", FakeBrush.class, "id"),
                method(M + "art-path-brush.drawing-curve-type", FakeBrush.class, "drawingCurveType"),
                method(M + "art-path-brush.width-coefficient", FakeBrush.class, "widthCoefficient"),
                method(M + "guid.value", FakeGuid.class, "value"),
                method(M + "id.value", FakeId.class, "value"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID, "cubism.editor-model.read"),
                selectors,
                FakeModelSource.class.getClassLoader());
    }

    private static StaticSelector type(final String alias, final Class<?> owner) {
        return StaticSelector.classSelector(alias, owner.getName().replace('.', '/'));
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final var m = owner.getMethod(name, params);
            return StaticSelector.method(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    MethodType.methodType(m.getReturnType(), params).toMethodDescriptorString());
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    public enum FakeCurveType {
        CUBIC,
        LINEAR
    }

    public static final class FakeStub {
        public void noop() {}
    }

    public static final class FakeList extends ArrayList<Object> {
        public FakeList() {}

        public boolean addItem(final Object item) {
            return super.add(item);
        }
    }

    public static final class FakeGuid {
        private final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeId {
        private final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeVector {
        float x;
        float y;

        public FakeVector(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }
    }

    public static final class FakeCurvePoint {
        FakeVector point;

        FakeCurvePoint(final float x, final float y) {
            this.point = new FakeVector(x, y);
        }

        public FakeVector point() {
            return point;
        }

        public void setPoint(final Object p) {
            this.point = (FakeVector) p;
        }
    }

    public static final class FakeColor {
        float r;
        float g;
        float b;
        float a;

        public FakeColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public float red() {
            return r;
        }

        public float green() {
            return g;
        }

        public float blue() {
            return b;
        }

        public float alpha() {
            return a;
        }

        public void setRed(final float r) {
            this.r = r;
        }

        public void setGreen(final float g) {
            this.g = g;
        }

        public void setBlue(final float b) {
            this.b = b;
        }

        public FakeColor() {
            this(1.0F, 1.0F, 1.0F, 1.0F);
        }

        public void setAlpha(final float a) {
            this.a = a;
        }
    }

    public static final class FakePoint {
        final String id;
        final FakeCurvePoint curvePosition;
        float width;
        float opacity;
        final FakeColor color;
        boolean corner;

        public FakePoint() {
            this("pt-new", 0, 0, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false);
        }

        FakePoint(
                final String id,
                final float x,
                final float y,
                final float width,
                final float opacity,
                final FakeColor color,
                final boolean corner) {
            this.id = id;
            this.curvePosition = new FakeCurvePoint(x, y);
            this.width = width;
            this.opacity = opacity;
            this.color = color;
            this.corner = corner;
        }

        public String id() {
            return id;
        }

        public FakeCurvePoint curvePosition() {
            return curvePosition;
        }

        public float width() {
            return width;
        }

        public float opacity() {
            return opacity;
        }

        public FakeColor color() {
            return color;
        }

        public boolean corner() {
            return corner;
        }

        public void setWidth(final float width) {
            this.width = width;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }
    }

    public static final class FakeForm {
        final FakeGuid guid;
        List<FakePoint> positions;
        int drawOrder;
        float opacity;
        FakeColor multiplyColor = new FakeColor(1.0F, 1.0F, 1.0F, 1.0F);
        FakeColor screenColor = new FakeColor(0.0F, 0.0F, 0.0F, 1.0F);

        FakeForm(final String guid, final List<FakePoint> points, final int drawOrder, final float opacity) {
            this.guid = new FakeGuid(guid);
            this.positions = new ArrayList<>(points);
            this.drawOrder = drawOrder;
            this.opacity = opacity;
        }

        public FakeGuid guid() {
            return guid;
        }

        public List<FakePoint> positions() {
            return positions;
        }

        @SuppressWarnings("unchecked")
        public void setPositions(final Object list) {
            this.positions = new ArrayList<>((List<FakePoint>) list);
        }

        public int drawOrder() {
            return drawOrder;
        }

        public float opacity() {
            return opacity;
        }

        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FakeColor multiplyColor() {
            return multiplyColor;
        }

        public FakeColor screenColor() {
            return screenColor;
        }

        public void setMultiplyColor(final Object color) {
            this.multiplyColor = (FakeColor) color;
        }

        public void setScreenColor(final Object color) {
            this.screenColor = (FakeColor) color;
        }
    }

    public static final class FakeParameter {
        final FakeGuid guid;
        final float min;
        final float def;
        final float max;

        FakeParameter(final String guid, final float min, final float def, final float max) {
            this.guid = new FakeGuid(guid);
            this.min = min;
            this.def = def;
            this.max = max;
        }

        public float minimum() {
            return min;
        }

        public float defaultValue() {
            return def;
        }

        public float maximum() {
            return max;
        }
    }

    public static final class FakeBinding {
        final FakeParameter parameter;
        final FakeId paramId;
        final List<Float> keys;

        FakeBinding(final FakeParameter parameter, final String paramId, final List<Float> keys) {
            this.parameter = parameter;
            this.paramId = new FakeId(paramId);
            this.keys = new ArrayList<>(keys);
        }

        public FakeParameter parameter() {
            return parameter;
        }

        public FakeGuid parameterGuid() {
            return parameter.guid;
        }

        public FakeId parameterId() {
            return paramId;
        }

        public List<Float> keys() {
            return keys;
        }
    }

    public static final class FakeKeyOnParam {
        final FakeBinding binding;
        final float value;

        FakeKeyOnParam(final FakeBinding binding, final float value) {
            this.binding = binding;
            this.value = value;
        }

        public FakeBinding binding() {
            return binding;
        }

        public float value() {
            return value;
        }
    }

    public static final class FakeAccessKey {
        final List<FakeKeyOnParam> coordinates;

        FakeAccessKey(final List<FakeKeyOnParam> coordinates) {
            this.coordinates = coordinates;
        }

        public List<FakeKeyOnParam> coordinates() {
            return coordinates;
        }
    }

    public static final class FakeKeyformOnGrid {
        final FakeAccessKey accessKey;

        FakeKeyformOnGrid(final FakeAccessKey accessKey) {
            this.accessKey = accessKey;
        }

        public FakeAccessKey accessKey() {
            return accessKey;
        }
    }

    public static final class FakeGrid {
        final List<FakeBinding> bindings;
        final java.util.Map<String, List<FakeKeyformOnGrid>> cellsForGuid = new java.util.LinkedHashMap<>();

        FakeGrid(final List<FakeBinding> bindings) {
            this.bindings = new ArrayList<>(bindings);
        }

        public List<FakeBinding> bindings() {
            return bindings;
        }

        public List<FakeKeyformOnGrid> formsForGuid(final Object guid) {
            final String key = ((FakeGuid) guid).value();
            return cellsForGuid.getOrDefault(key, List.of());
        }
    }

    public static final class FakeMorphTarget {
        final Float keyValue;
        final FakeGuid keyformGuid;
        final FakeGuid parameterGuid;

        FakeMorphTarget(final Float keyValue, final String keyformGuid, final String parameterGuid) {
            this.keyValue = keyValue;
            this.keyformGuid = new FakeGuid(keyformGuid);
            this.parameterGuid = new FakeGuid(parameterGuid);
        }

        public Float keyValue() {
            return keyValue;
        }

        public FakeGuid keyformGuid() {
            return keyformGuid;
        }

        public FakeGuid parameterGuid() {
            return parameterGuid;
        }
    }

    public static final class FakeMorphTargetSet {
        final List<FakeMorphTarget> targets;

        FakeMorphTargetSet(final List<FakeMorphTarget> targets) {
            this.targets = targets;
        }

        public List<FakeMorphTarget> morphTargets() {
            return targets;
        }
    }

    public static final class FakeArtPathSource {
        final FakeGuid guid = new FakeGuid("art-path-source-guid");
        final FakeGuid brushGuid = new FakeGuid("brush-guid-1");
        final FakeParameter paramX = new FakeParameter("param-x", -1.0F, 0.0F, 1.0F);
        final FakeBinding bindingX = new FakeBinding(paramX, "ParamX", List.of(-1.0F, 0.0F, 1.0F));
        final List<FakeForm> forms = new ArrayList<>();
        final FakeKeyformOnGrid cellNeg =
                new FakeKeyformOnGrid(new FakeAccessKey(List.of(new FakeKeyOnParam(bindingX, -1.0F))));
        final FakeKeyformOnGrid cellDef =
                new FakeKeyformOnGrid(new FakeAccessKey(List.of(new FakeKeyOnParam(bindingX, 0.0F))));
        final FakeKeyformOnGrid cellPos =
                new FakeKeyformOnGrid(new FakeAccessKey(List.of(new FakeKeyOnParam(bindingX, 1.0F))));
        final FakeGrid grid;
        final FakeMorphTargetSet morphTargetSet;

        FakeArtPathSource() {
            final FakeForm fNeg = new FakeForm(
                    "f-neg",
                    List.of(
                            new FakePoint("pt-0", -10, 0, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false),
                            new FakePoint("pt-1", -5, 5, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false)),
                    500,
                    1.0F);
            final FakeForm fDef = new FakeForm(
                    "f-def",
                    List.of(
                            new FakePoint("pt-0", 0, 0, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false),
                            new FakePoint("pt-1", 5, 5, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false)),
                    501,
                    1.0F);
            final FakeForm fPos = new FakeForm(
                    "f-pos",
                    List.of(
                            new FakePoint("pt-0", 10, 20, 2.5F, 0.75F, new FakeColor(0.2F, 0.4F, 0.6F, 0.9F), true),
                            new FakePoint("pt-1", 15, 25, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false)),
                    502,
                    0.85F);
            final FakeForm fMorph = new FakeForm(
                    "morph-1",
                    List.of(
                            new FakePoint("pt-0", 1, 2, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false),
                            new FakePoint("pt-1", 6, 7, 1.0F, 1.0F, new FakeColor(1, 1, 1, 1), false)),
                    503,
                    1.0F);
            forms.addAll(List.of(fNeg, fDef, fPos, fMorph));
            this.grid = new FakeGrid(List.of(bindingX));
            this.grid.cellsForGuid.put("f-neg", List.of(cellNeg));
            this.grid.cellsForGuid.put("f-def", List.of(cellDef));
            this.grid.cellsForGuid.put("f-pos", List.of(cellPos));
            this.morphTargetSet = new FakeMorphTargetSet(List.of(new FakeMorphTarget(1.0F, "morph-1", "morph-p")));
        }

        public FakeGuid guid() {
            return guid;
        }

        public boolean closed() {
            return true;
        }

        public FakeGuid brushGuid() {
            return brushGuid;
        }

        public FakeCurveType lineAlgorithm() {
            return FakeCurveType.CUBIC;
        }

        public FakeGrid grid() {
            return grid;
        }

        public List<FakeForm> keyforms() {
            return forms;
        }

        public FakeMorphTargetSet morphTargetSet() {
            return morphTargetSet;
        }

        public FakeStub handler() {
            return new FakeStub();
        }
    }

    public static final class FakeBrush {
        final FakeGuid guid;
        final String name;
        final FakeId id;
        final FakeCurveType curveType;
        final float widthCoefficient;

        FakeBrush(
                final String guid,
                final String name,
                final String id,
                final FakeCurveType curveType,
                final float widthCoefficient) {
            this.guid = new FakeGuid(guid);
            this.name = name;
            this.id = new FakeId(id);
            this.curveType = curveType;
            this.widthCoefficient = widthCoefficient;
        }

        public FakeGuid guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public FakeId id() {
            return id;
        }

        public FakeCurveType drawingCurveType() {
            return curveType;
        }

        public float widthCoefficient() {
            return widthCoefficient;
        }
    }

    public static final class FakeBrushSetting {
        final List<FakeBrush> brushes = List.of(
                new FakeBrush("brush-guid-1", "Ink Pen", "BrushInk", FakeCurveType.CUBIC, 1.5F),
                new FakeBrush("brush-guid-2", "Soft Hair", "BrushHair", FakeCurveType.LINEAR, 0.8F));

        public List<FakeBrush> brushes() {
            return brushes;
        }
    }

    public static final class FakeModelSource {
        final FakeBrushSetting setting = new FakeBrushSetting();

        public FakeBrushSetting brushSetting() {
            return setting;
        }
    }
}
