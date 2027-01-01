package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.AxisView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CellView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.CoordinateView;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformSelectionSupport.Selection;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

public final class EditorPartKeyformAndAliasContractTest {

    @Test
    void partAndAlias53ContractsDegradeGracefullyOn5203() {
        final VerifiedMemberResolver resolver5203 = TestVerifiedResolvers.create(
                "5.2.03",
                "adapter.editor-model.readwrite",
                Set.of(
                        "cubism.editor-model.read",
                        "cubism.editor-history.read",
                        EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                        EditorPartTreeSelectorContract.CAPABILITY_ID),
                EditorTestFixtures.hierarchySelectors(),
                EditorTestFixtures.Host.class.getClassLoader());

        final EditorTestFixtures.ModelSource source = new EditorTestFixtures.ModelSource();
        final EditorTestFixtures.PartSource partSource = new EditorTestFixtures.PartSource("PartClip");
        final EditorTestFixtures.HostPart hostPart = new EditorTestFixtures.HostPart("PartClip", partSource);
        source.sources.add(partSource);
        source.model = new EditorTestFixtures.Model();
        source.model.parts.add(hostPart);
        final EditorTestFixtures.Document doc = new EditorTestFixtures.Document(source);
        EditorTestFixtures.Host.install(new Object() {
            @SuppressWarnings("unused")
            final EditorTestFixtures.Document document = doc;
        });

        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver5203, "session-52");
        final Part part = access.active().parts().find(new PartId("PartClip"));

        assertThrows(UnsupportedOperationException.class, part::blendMode);
        assertThrows(UnsupportedOperationException.class, part::colorComposition);
        assertThrows(UnsupportedOperationException.class, () -> part.setColorComposition(ColorComposition.MULTIPLY));
        assertThrows(IllegalArgumentException.class, () -> part.setColorComposition(ColorComposition.UNKNOWN));
        assertThrows(UnsupportedOperationException.class, part::authoringSnapshot);
        assertThrows(UnsupportedOperationException.class, () -> part.ordinaryKeyform(List.of()));
        assertEquals(
                OrdinaryKeyformWriteSupport.Check.ABSENT,
                part.ordinaryKeyformWriteSupport().writerSelectors());

        assertThrows(UnsupportedOperationException.class, () -> access.active().aliases());
    }

    @Test
    void partAndAliasRejectDuplicateNativeFormGuids() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.00",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read"),
                List.of(
                        method(
                                "cubism.editor-model.part-source.keyforms",
                                NativeKeyformSource.class,
                                "forms",
                                desc(List.class)),
                        method(
                                "cubism.editor-model.alias-source.keyforms",
                                NativeKeyformSource.class,
                                "forms",
                                desc(List.class)),
                        method(
                                "cubism.editor-history.semantic.form.guid",
                                NativeKeyform.class,
                                "guid",
                                desc(NativeFormGuid.class)),
                        method(
                                "cubism.editor-model.form-guid.value",
                                NativeFormGuid.class,
                                "value",
                                desc(String.class))),
                NativeKeyformSource.class.getClassLoader());

        final NativeKeyform unique = new NativeKeyform(new NativeFormGuid("form-unique"));
        final NativeKeyform dupA = new NativeKeyform(new NativeFormGuid("form-dup"));
        final NativeKeyform dupB = new NativeKeyform(new NativeFormGuid("form-dup"));
        final NativeKeyformSource source = new NativeKeyformSource(List.of(unique, dupA, dupB));

        for (final String alias :
                List.of("cubism.editor-model.part-source.keyforms", "cubism.editor-model.alias-source.keyforms")) {
            assertSame(
                    unique,
                    EditorKeyformSelectionSupport.nativeForm(
                            resolver, source, alias, "form-unique", () -> new IllegalStateException("stale")));
            assertThrows(
                    IllegalStateException.class,
                    () -> EditorKeyformSelectionSupport.nativeForm(
                            resolver, source, alias, "form-dup", () -> new IllegalStateException("stale")));
        }
    }

    @Test
    void partAndAliasRejectDuplicateDeclaredAxisKeys() {
        final List<AxisView> duplicateKeyAxes = List.of(new AxisView("param-1", 0.0f, List.of(0.0f, 0.0f, 1.0f)));
        final List<CellView> cells = List.of(
                new CellView("form-0", List.of(new CoordinateView("param-1", 0.0f))),
                new CellView("form-1", List.of(new CoordinateView("param-1", 1.0f))));
        final List<CoordinateView> requested = List.of(new CoordinateView("param-1", 1.0f));

        for (final String label : List.of("Part", "Alias")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorKeyformSelectionSupport.select(
                            duplicateKeyAxes, cells, Set.of(), requested, label, true));
        }
    }

    @Test
    void partAndAliasRequireAxisDefaultValueToBeDeclaredKey() {
        final List<AxisView> undeclaredDefaultAxes = List.of(new AxisView("param-1", 0.5f, List.of(0.0f, 1.0f)));
        final List<CellView> cellsWithUndeclaredDefault = List.of(
                new CellView("form-0", List.of(new CoordinateView("param-1", 0.0f))),
                new CellView("form-half", List.of(new CoordinateView("param-1", 0.5f))),
                new CellView("form-1", List.of(new CoordinateView("param-1", 1.0f))));
        final List<CoordinateView> requested = List.of(new CoordinateView("param-1", 1.0f));

        assertEquals(
                Optional.empty(),
                EditorKeyformSelectionSupport.optionalDefaultFormGuid(
                        undeclaredDefaultAxes, cellsWithUndeclaredDefault, true));

        for (final String label : List.of("Part", "Alias")) {
            final Selection selection = EditorKeyformSelectionSupport.select(
                    undeclaredDefaultAxes, cellsWithUndeclaredDefault, Set.of(), requested, label, true);
            assertEquals("form-1", selection.formGuid());
            assertEquals(Optional.empty(), selection.defaultFormGuid());
            assertFalse(EditorKeyformSelectionSupport.isDefaultForm(selection.defaultFormGuid(), selection.formGuid()));
        }

        final List<AxisView> declaredDefaultAxes = List.of(new AxisView("param-1", 0.0f, List.of(0.0f, 1.0f)));
        final List<CellView> cells = List.of(
                new CellView("form-0", List.of(new CoordinateView("param-1", 0.0f))),
                new CellView("form-1", List.of(new CoordinateView("param-1", 1.0f))));
        assertEquals(
                Optional.of("form-0"),
                EditorKeyformSelectionSupport.optionalDefaultFormGuid(declaredDefaultAxes, cells, true));
        for (final String label : List.of("Part", "Alias")) {
            final Selection defaultSelection = EditorKeyformSelectionSupport.select(
                    declaredDefaultAxes, cells, Set.of(), List.of(new CoordinateView("param-1", 0.0f)), label, true);
            assertTrue(EditorKeyformSelectionSupport.isDefaultForm(
                    defaultSelection.defaultFormGuid(), defaultSelection.formGuid()));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> EditorKeyformSelectionSupport.requireNotDefaultForm(
                            defaultSelection.defaultFormGuid(), defaultSelection.formGuid(), "default denied"));
        }
    }

    @Test
    void partAndAliasRejectEmptyAxes() {
        for (final String label : List.of("Part", "Alias")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorKeyformSelectionSupport.select(List.of(), List.of(), Set.of(), List.of(), label, true));
        }
        assertEquals(
                Optional.empty(), EditorKeyformSelectionSupport.optionalDefaultFormGuid(List.of(), List.of(), true));
    }

    public static final class NativeKeyformSource {
        private final List<NativeKeyform> forms;

        NativeKeyformSource(final List<NativeKeyform> forms) {
            this.forms = forms;
        }

        @SuppressWarnings("unused")
        public List<NativeKeyform> forms() {
            return forms;
        }
    }

    public static final class NativeKeyform {
        private final NativeFormGuid guid;

        NativeKeyform(final NativeFormGuid guid) {
            this.guid = guid;
        }

        @SuppressWarnings("unused")
        public NativeFormGuid guid() {
            return guid;
        }
    }

    public static final class NativeFormGuid {
        private final String value;

        NativeFormGuid(final String value) {
            this.value = value;
        }

        @SuppressWarnings("unused")
        public String value() {
            return value;
        }
    }
}
