package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link GenericUndoableDecoder} selection-state filtering and branch priority.
 */
class GenericUndoableDecoderTest {

    @Test
    void targetlessGenericUndoableFallsBackToGenericUndoForMissingEmptyOrUnchangedSelections() {
        final VerifiedMemberResolver resolver = resolver(selectorsWithSelection());
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. Both selection lists null -> genericUndo
        assertGenericUndo(decode(decoder, registry, resolver, new BaseUndoable(null, null), "Null selections"));

        // 2. Both selection lists empty [] -> [] -> genericUndo
        assertGenericUndo(
                decode(decoder, registry, resolver, new BaseUndoable(List.of(), List.of()), "Empty selections"));

        // 3. Identical non-empty selection lists [a] -> [a] -> genericUndo
        assertGenericUndo(decode(
                decoder, registry, resolver, new BaseUndoable(List.of("item-a"), List.of("item-a")), "Same selection"));

        // 4. Same host object instance without custom equals() -> genericUndo
        final Object opaqueHostObj = new Object();
        assertGenericUndo(decode(
                decoder,
                registry,
                resolver,
                new BaseUndoable(List.of(opaqueHostObj), List.of(opaqueHostObj)),
                "Same opaque host instance"));

        // 5. Single-sided empty list [] -> null and null -> [] -> genericUndo
        assertGenericUndo(
                decode(decoder, registry, resolver, new BaseUndoable(List.of(), null), "Pre empty post null"));
        assertGenericUndo(
                decode(decoder, registry, resolver, new BaseUndoable(null, List.of()), "Pre null post empty"));

        // 6. Throwing selection getter -> safe fallback to genericUndo
        assertGenericUndo(decode(decoder, registry, resolver, new ThrowingSelectionUndoable(), "Throwing getter"));
    }

    @Test
    void targetlessGenericUndoableEmitsDocumentSelectionAndChangeSelectionForEffectiveChanges() {
        final VerifiedMemberResolver resolver = resolver(selectorsWithSelection());
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. [] -> [a] preserves "0" -> "1"
        assertSelectionChange(
                decode(decoder, registry, resolver, new BaseUndoable(List.of(), List.of("a")), "Select one"),
                Optional.of("0"),
                Optional.of("1"));

        // 2. [a] -> [] preserves "1" -> "0"
        assertSelectionChange(
                decode(decoder, registry, resolver, new BaseUndoable(List.of("a"), List.of()), "Clear selection"),
                Optional.of("1"),
                Optional.of("0"));

        // 3. [a] -> [b] preserves "1" -> "1"
        assertSelectionChange(
                decode(decoder, registry, resolver, new BaseUndoable(List.of("a"), List.of("b")), "Switch selection"),
                Optional.of("1"),
                Optional.of("1"));

        // 4. Distinct opaque host instances without custom equals() -> effective change "1" -> "1"
        assertSelectionChange(
                decode(
                        decoder,
                        registry,
                        resolver,
                        new BaseUndoable(List.of(new Object()), List.of(new Object())),
                        "Switch opaque instances"),
                Optional.of("1"),
                Optional.of("1"));

        // 5. Single-sided non-empty list [a] -> null and null -> [a]
        assertSelectionChange(
                decode(decoder, registry, resolver, new BaseUndoable(List.of("a"), null), "Pre non-empty only"),
                Optional.of("1"),
                Optional.empty());
        assertSelectionChange(
                decode(decoder, registry, resolver, new BaseUndoable(null, List.of("a", "b")), "Post non-empty only"),
                Optional.empty(),
                Optional.of("2"));
    }

    @Test
    void targetlessFallbackWhenSelectionAliasesAreUnauthorizedEmitsGenericUndo() {
        final VerifiedMemberResolver resolver = resolver(selectorsWithoutSelection());
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        assertGenericUndo(decode(
                decoder,
                registry,
                resolver,
                new BaseUndoable(List.of(), List.of("a")),
                "Unauthorized selection aliases"));
    }

    @Test
    void coreTargetWithoutSemanticPropertyDoesNotEmitSelectionWhenSelectionChanges() {
        final VerifiedMemberResolver resolver = resolver(selectorsWithSelection());
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final LambdaUndoDouble entry =
                new LambdaUndoDouble(new WarpDeformerDouble("warp-1", "BodyWarp"), List.of(), List.of("sel-1"));
        final HistoryEntryDetail detail = decode(decoder, registry, resolver, entry, "Core target lambda");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO,
                detail.degradationCode().orElseThrow());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals(Optional.of("warp-1"), detail.targets().get(0).id());
        assertEquals("genericUndo", detail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryEditContext.Kind.DOCUMENT,
                detail.changes().get(0).context().kind());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(detail).operation());
    }

    private static HistoryEntryDetail decode(
            final GenericUndoableDecoder decoder,
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label) {
        final NativeHistoryDecodeResult result =
                decoder.decode(entry, label, new NativeHistoryDecodeContext(resolver), 0, registry);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        return result.detail().orElseThrow();
    }

    private static void assertGenericUndo(final HistoryEntryDetail detail) {
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_BASE_FALLBACK,
                detail.degradationCode().orElseThrow());
        assertEquals("DOCUMENT", detail.targets().get(0).type());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(Optional.of("genericUndo"), change.property());
        assertEquals(HistoryEditContext.Kind.DOCUMENT, change.context().kind());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(detail).operation());
    }

    private static void assertSelectionChange(
            final HistoryEntryDetail detail,
            final Optional<String> expectedBefore,
            final Optional<String> expectedAfter) {
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_BASE_FALLBACK,
                detail.degradationCode().orElseThrow());
        assertEquals("DOCUMENT", detail.targets().get(0).type());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(Optional.of("selection"), change.property());
        assertEquals(expectedBefore, change.before());
        assertEquals(expectedAfter, change.after());
        assertEquals(HistoryEditContext.Kind.DOCUMENT, change.context().kind());
        assertEquals(
                CubismOperation.CHANGE_SELECTION,
                NativeHistoryOperations.resolve(detail).operation());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                GenericUndoableDecoderTest.class.getClassLoader());
    }

    private static List<StaticSelector> selectorsWithoutSelection() {
        final List<StaticSelector> s = new ArrayList<>();
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.undoable.class", internal(BaseUndoable.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.lambda-undo.class", internal(LambdaUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.target-data",
                LambdaUndoDouble.class,
                "getTargetData",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-model.id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.part-source.class", internal(SelectionUndoDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(SelectionUndoDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.deformer-source.class", internal(WarpDeformerDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.warp-source.class", internal(WarpDeformerDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.warp-deformer-source.class", internal(WarpDeformerDouble.class)));
        s.add(method(
                "cubism.editor-model.deformer-source.id", WarpDeformerDouble.class, "getId", desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                WarpDeformerDouble.class,
                "getId",
                desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                WarpDeformerDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.deformer-source.name",
                WarpDeformerDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        return s;
    }

    private static List<StaticSelector> selectorsWithSelection() {
        final List<StaticSelector> s = new ArrayList<>(selectorsWithoutSelection());
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.selection.class", internal(SelectionUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.entry.pre-selection",
                BaseUndoable.class,
                "getPreSelectionState",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.entry.post-selection",
                BaseUndoable.class,
                "getPostSelectionState",
                "()Ljava/util/List;"));
        return s;
    }

    public static class BaseUndoable {
        private final List<?> preSelection;
        private final List<?> postSelection;

        BaseUndoable(final List<?> preSelection, final List<?> postSelection) {
            this.preSelection = preSelection;
            this.postSelection = postSelection;
        }

        public List<?> getPreSelectionState() {
            return preSelection;
        }

        public List<?> getPostSelectionState() {
            return postSelection;
        }
    }

    public static final class SelectionUndoDouble extends BaseUndoable {
        SelectionUndoDouble(final List<?> preSelection, final List<?> postSelection) {
            super(preSelection, postSelection);
        }
    }

    public static final class ThrowingSelectionUndoable extends BaseUndoable {
        ThrowingSelectionUndoable() {
            super(null, null);
        }

        @Override
        public List<?> getPreSelectionState() {
            throw new IllegalStateException("Simulated host selection getter failure");
        }

        @Override
        public List<?> getPostSelectionState() {
            throw new IllegalStateException("Simulated host selection getter failure");
        }
    }

    public static final class LambdaUndoDouble extends BaseUndoable {
        private final Object targetData;

        LambdaUndoDouble(final Object targetData, final List<?> preSelection, final List<?> postSelection) {
            super(preSelection, postSelection);
            this.targetData = targetData;
        }

        public Object getTargetData() {
            return targetData;
        }
    }

    public static final class IdDouble {
        private final String value;

        IdDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class WarpDeformerDouble {
        private final IdDouble id;
        private final String name;

        WarpDeformerDouble(final String id, final String name) {
            this.id = new IdDouble(id);
            this.name = name;
        }

        public IdDouble getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }
}
