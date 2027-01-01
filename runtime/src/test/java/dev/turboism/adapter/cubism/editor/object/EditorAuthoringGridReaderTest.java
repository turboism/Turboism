package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest;
import dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.Binding;
import dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.NativeColor;
import dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.Source;
import dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.StoredForm;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.Messages;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class EditorAuthoringGridReaderTest {
    private static final String SLICE_ID = "adapter.editor-test.authoring-grid-reader";
    private static final String MODEL_READ = "cubism.editor-model.read";
    private static final String HISTORY_READ = "cubism.editor-history.read";
    private static final String M = "cubism.editor-model.";

    private record TestAxis(
            String parameterGuid,
            ParameterId parameterId,
            float minimum,
            float defaultValue,
            float maximum,
            List<Float> keys) {}

    private record TestCoordinate(String parameterGuid, float value) {}

    private record TestCell(String formGuid, List<TestCoordinate> coordinates) {}

    private record TestMorphKey(String parameterGuid, String formGuid, Optional<Float> keyValue) {}

    @Test
    void rejectsOffEdtThreadWithCallerMessageAndAllowsEdt() {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> EditorAuthoringGridReader.requireEditorThread("custom EDT requirement"));
        assertEquals("custom EDT requirement", error.getMessage());

        EditorHostThread.dispatch("edt check", () -> {
            EditorAuthoringGridReader.requireEditorThread("custom EDT requirement");
            return null;
        });
    }

    @Test
    void validatesGenerationCapabilitiesAndRequiredAliases() {
        final Set<String> capabilities = Set.of(MODEL_READ, HISTORY_READ);
        final Set<String> requiredAliases = Set.of(M + "guid.value", M + "form-guid.value");

        final var valid = new EditorAuthoringGridReader(resolver("5.3.02", capabilities, false, false));
        assertTrue(valid.isAuthorized(SLICE_ID, capabilities, requiredAliases));
        valid.requireAuthorized(
                SLICE_ID, capabilities, requiredAliases, () -> new UnsupportedOperationException("unavailable"));

        final var unreviewed = new EditorAuthoringGridReader(resolver("5.4.00", capabilities, false, false));
        assertFalse(unreviewed.isAuthorized(SLICE_ID, capabilities, requiredAliases));
        final UnsupportedOperationException unreviewedError = assertThrows(
                UnsupportedOperationException.class,
                () -> unreviewed.requireAuthorized(
                        SLICE_ID,
                        capabilities,
                        requiredAliases,
                        () -> new UnsupportedOperationException("unreviewed generation")));
        assertEquals("unreviewed generation", unreviewedError.getMessage());

        final var missingCapability =
                new EditorAuthoringGridReader(resolver("5.3.02", Set.of(MODEL_READ), false, false));
        assertFalse(missingCapability.isAuthorized(SLICE_ID, capabilities, requiredAliases));

        final var missingAlias = new EditorAuthoringGridReader(resolver("5.3.02", capabilities, false, false));
        assertFalse(missingAlias.isAuthorized(SLICE_ID, capabilities, Set.of(M + "missing.alias")));
    }

    @Test
    void rejectsDuplicateGridBindingWithCallerMessage() {
        final Source source = new Source();
        source.grid.bindings.add(source.grid.bindings.get(0));
        final var reader =
                new EditorAuthoringGridReader(resolver("5.3.02", Set.of(MODEL_READ, HISTORY_READ), false, false));

        final IllegalStateException error = EditorHostThread.dispatch(
                "duplicate binding test",
                () -> assertThrows(
                        IllegalStateException.class,
                        () -> reader.readGrid(source, TestAxis::new, "duplicate custom binding")));
        assertEquals("duplicate custom binding", error.getMessage());
    }

    @Test
    void rejectsForeignGridBindingWithCallerMessage() {
        final Source source = new Source();
        final var reader =
                new EditorAuthoringGridReader(resolver("5.3.02", Set.of(MODEL_READ, HISTORY_READ), false, false));

        final IllegalStateException error = EditorHostThread.dispatch("foreign binding test", () -> {
            source.grid.rows.get("f0").get(0).key().coordinates().get(0).binding = new Binding("foreign");
            final var parsedGrid = reader.readGrid(source, TestAxis::new, "duplicate binding");
            return assertThrows(
                    IllegalStateException.class,
                    () -> reader.readFormsAndCells(
                            parsedGrid,
                            source.forms,
                            EmptyGridRowsPolicy.RETAIN,
                            TestAxis::parameterGuid,
                            (guid, form) -> guid,
                            TestCoordinate::new,
                            TestCell::new,
                            "foreign custom binding"));
        });
        assertEquals("foreign custom binding", error.getMessage());
    }

    @Test
    void retainsOrSkipsEmptyGridRowsAccordingToPolicy() {
        final Source source = new Source();
        final var reader =
                new EditorAuthoringGridReader(resolver("5.3.02", Set.of(MODEL_READ, HISTORY_READ), false, false));

        EditorHostThread.dispatch("empty grid rows policy test", () -> {
            final var parsedGrid = reader.readGrid(source, TestAxis::new, "duplicate binding");

            final var retained = reader.readFormsAndCells(
                    parsedGrid,
                    source.forms,
                    EmptyGridRowsPolicy.RETAIN,
                    TestAxis::parameterGuid,
                    (guid, form) -> guid,
                    TestCoordinate::new,
                    TestCell::new,
                    "foreign binding");
            assertEquals(10, retained.forms().size());
            assertTrue(retained.forms().contains("m05"));
            assertTrue(retained.forms().contains("m10"));
            assertEquals(9, retained.cells().size());

            final var skipped = reader.readFormsAndCells(
                    parsedGrid,
                    source.forms,
                    EmptyGridRowsPolicy.SKIP,
                    TestAxis::parameterGuid,
                    (guid, form) -> guid,
                    TestCoordinate::new,
                    TestCell::new,
                    "foreign binding");
            assertEquals(8, skipped.forms().size());
            assertFalse(skipped.forms().contains("m05"));
            assertFalse(skipped.forms().contains("m10"));
            assertEquals(9, skipped.cells().size());
            return null;
        });
    }

    @Test
    void probesOptionalOpacityAndColorAndDegradesCleanlyWhenMissingOrNull() {
        final Source source = new Source();
        final StoredForm form = source.forms.get(0);
        form.storedOpacity = 0.4F;
        form.storedMultiplyColor = new NativeColor(0.2F, 0.3F, 0.4F, 0.5F);
        form.storedScreenColor = null;

        final var withoutExtras =
                new EditorAuthoringGridReader(resolver("5.3.02", Set.of(MODEL_READ, HISTORY_READ), false, false));
        assertFalse(withoutExtras.isOpacityReadable(SLICE_ID, M + "drawable-form.opacity"));
        assertFalse(withoutExtras.isColorReadable(
                SLICE_ID, M + "drawable-form.multiply-color", M + "drawable-form.screen-color"));

        final var withExtras =
                new EditorAuthoringGridReader(resolver("5.3.02", Set.of(MODEL_READ, HISTORY_READ), true, true));
        assertTrue(withExtras.isOpacityReadable(SLICE_ID, M + "drawable-form.opacity"));
        assertTrue(withExtras.isColorReadable(
                SLICE_ID, M + "drawable-form.multiply-color", M + "drawable-form.screen-color"));

        EditorHostThread.dispatch("optional opacity and color test", () -> {
            assertEquals(Optional.empty(), withoutExtras.readOptionalOpacity(false, M + "drawable-form.opacity", form));
            assertEquals(
                    Optional.empty(), withoutExtras.readOptionalColor(false, M + "drawable-form.multiply-color", form));

            assertEquals(Optional.of(0.4F), withExtras.readOptionalOpacity(true, M + "drawable-form.opacity", form));
            assertEquals(
                    Optional.of(new Color(0.2F, 0.3F, 0.4F, 0.5F)),
                    withExtras.readOptionalColor(true, M + "drawable-form.multiply-color", form));
            assertEquals(Optional.empty(), withExtras.readOptionalColor(true, M + "drawable-form.screen-color", form));
            return null;
        });
    }

    @Test
    void readsMorphKeysAndUsesCallerCoercionMessages() {
        final Source source = new Source();
        final var reader = new EditorAuthoringGridReader(
                resolver("5.3.02", Set.of(MODEL_READ, HISTORY_READ), false, false),
                new Messages("custom missing id", "custom bad list", "custom bad float"));

        EditorHostThread.dispatch("morph keys and coercion messages test", () -> {
            final List<TestMorphKey> morphKeys = reader.readMorphKeys(source, TestMorphKey::new);
            assertEquals(4, morphKeys.size());
            assertEquals(
                    List.of(Optional.of(0.5F), Optional.of(1.0F), Optional.empty(), Optional.of(0.0F)),
                    morphKeys.stream().map(TestMorphKey::keyValue).toList());
            assertEquals(
                    List.of("m05", "m10", "f4", "f4"),
                    morphKeys.stream().map(TestMorphKey::formGuid).toList());

            assertEquals(
                    "custom missing id",
                    assertThrows(IllegalStateException.class, () -> reader.text(" "))
                            .getMessage());
            assertEquals(
                    "custom bad list",
                    assertThrows(IllegalStateException.class, () -> reader.list("not-a-list"))
                            .getMessage());
            assertEquals(
                    "custom bad float",
                    assertThrows(IllegalStateException.class, () -> reader.number(Float.NaN))
                            .getMessage());
            return null;
        });
    }

    private static VerifiedMemberResolver resolver(
            final String version,
            final Set<String> capabilities,
            final boolean includeOpacity,
            final boolean includeColor) {
        final var selectors = new ArrayList<StaticSelector>(EditorArtMeshAuthoringReadAccessTest.selectors());
        if (includeOpacity) {
            selectors.add(method(M + "drawable-form.opacity", StoredForm.class, "opacity"));
        }
        if (includeColor) {
            selectors.add(method(M + "drawable-form.multiply-color", StoredForm.class, "multiplyColor"));
            selectors.add(method(M + "drawable-form.screen-color", StoredForm.class, "screenColor"));
            selectors.add(method(M + "float-color.red", NativeColor.class, "red"));
            selectors.add(method(M + "float-color.green", NativeColor.class, "green"));
            selectors.add(method(M + "float-color.blue", NativeColor.class, "blue"));
            selectors.add(method(M + "float-color.alpha", NativeColor.class, "alpha"));
        }
        return TestVerifiedResolvers.create(version, SLICE_ID, capabilities, selectors, Source.class.getClassLoader());
    }
}
