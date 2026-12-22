package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** Verifies structural decoding and fail-closed value rules of {@link PropertyUndoDecoder}. */
class PropertyUndoDecoderTest {

    @Test
    void decodesVerifiedPartNamePropertyUndoIntoFullSemanticDetail() {
        final VerifiedMemberResolver resolver = resolver();
        final FakePartSource part = new FakePartSource(new FakeId("PartHead"), "OldHead");
        final FakePropertyUndo entry = new FakePropertyUndo("localName", part, "OldHead", "NewHead");

        final NativeHistoryDecodeResult result = decode(resolver, entry, "Rename Part");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("PART", detail.targets().get(0).type());
        assertEquals(Optional.of("PartHead"), detail.targets().get(0).id());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(Optional.of("name"), change.property());
        assertEquals(Optional.of("OldHead"), change.before());
        assertEquals(Optional.of("NewHead"), change.after());
        assertEquals(HistoryEditContext.Kind.OBJECT, change.context().kind());
        assertEquals(
                CubismOperation.SET_PART_NAME,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void decodesVerifiedArtMeshBooleanPropertyUndo() {
        final VerifiedMemberResolver resolver = resolver();
        final FakeArtMeshSource mesh = new FakeArtMeshSource(new FakeId("MeshEye"), "Eye");
        final FakePropertyUndo entry = new FakePropertyUndo("isVisible", mesh, Boolean.TRUE, Boolean.FALSE);

        final NativeHistoryDecodeResult result = decode(resolver, entry, "Toggle Visibility");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(Optional.of("visible"), detail.changes().get(0).property());
        assertEquals(Optional.of("true"), detail.changes().get(0).before());
        assertEquals(Optional.of("false"), detail.changes().get(0).after());
        assertEquals(
                CubismOperation.SET_DRAWABLE_VISIBLE,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void missingPostStateReturnsUnsupportedWithDiagnostic() {
        final VerifiedMemberResolver resolver = resolver();
        final FakeArtMeshSource mesh = new FakeArtMeshSource(new FakeId("MeshEye"), "Eye");
        final FakePropertyUndo entry = new FakePropertyUndo("locked", mesh, Boolean.FALSE, null);

        final NativeHistoryDecodeResult result = decode(resolver, entry, "Toggle Lock");

        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, result.outcome());
        assertEquals("history.detail.post-state-unavailable", result.diagnosticId());
    }

    @Test
    void unknownNativeValueNeverCallsToStringAndMarksDiagnostic() {
        final VerifiedMemberResolver resolver = resolver();
        final FakePartSource part = new FakePartSource(new FakeId("PartHead"), "Head");
        final AtomicBoolean toStringCalled = new AtomicBoolean();
        final Object opaque = new Object() {
            @Override
            public String toString() {
                toStringCalled.set(true);
                return "should-never-be-called";
            }
        };
        final FakePropertyUndo entry = new FakePropertyUndo("name", part, opaque, "NewHead");

        final NativeHistoryDecodeResult result = decode(resolver, entry, "Edit");

        assertFalse(toStringCalled.get(), "PropertyUndoDecoder must never call toString() on unknown objects");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, result.outcome());
        assertEquals("history.detail.value-unsupported", result.diagnosticId());
    }

    @Test
    void unallowlistedPropertyReturnsUnsupported() {
        final VerifiedMemberResolver resolver = resolver();
        final FakePartSource part = new FakePartSource(new FakeId("PartHead"), "Head");
        final FakePropertyUndo entry = new FakePropertyUndo("unknownInternalFlag", part, Boolean.TRUE, Boolean.FALSE);

        final NativeHistoryDecodeResult result = decode(resolver, entry, "Edit");

        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, result.outcome());
    }

    private static NativeHistoryDecodeResult decode(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final NativeHistoryDecodeContext context = new NativeHistoryDecodeContext(resolver);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        return new PropertyUndoDecoder().decode(entry, label, context, 0, registry);
    }

    private static VerifiedMemberResolver resolver() {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "slice",
                Set.of("cap"),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.property.class", internal(FakePropertyUndo.class)),
                        method(
                                "cubism.editor-history.semantic.property.name",
                                FakePropertyUndo.class,
                                "getPropertyName",
                                "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-history.semantic.property.object",
                                FakePropertyUndo.class,
                                "getObject",
                                "()Ljava/lang/Object;"),
                        method(
                                "cubism.editor-history.semantic.property.previous",
                                FakePropertyUndo.class,
                                "getPreviousValue",
                                "()Ljava/lang/Object;"),
                        method(
                                "cubism.editor-history.semantic.property.post",
                                FakePropertyUndo.class,
                                "getPostValue",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.art-mesh-source.class", internal(FakeArtMeshSource.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.part-source.class", internal(FakePartSource.class)),
                        method(
                                "cubism.editor-model.parameter-controllable-source.id",
                                FakeSourceBase.class,
                                "getId",
                                "()L" + internal(FakeId.class) + ";"),
                        method(
                                "cubism.editor-model.parameter-controllable-source.local-name",
                                FakeSourceBase.class,
                                "getLocalName",
                                "()Ljava/lang/String;"),
                        method("cubism.editor-model.id.value", FakeId.class, "getIdString", "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-model.part-source.id",
                                FakeSourceBase.class,
                                "getId",
                                "()L" + internal(FakeId.class) + ";"),
                        method(
                                "cubism.editor-model.part-id.value",
                                FakeId.class,
                                "getIdString",
                                "()Ljava/lang/String;")),
                PropertyUndoDecoderTest.class.getClassLoader());
    }

    public static final class FakeId {
        private final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }

    public abstract static class FakeSourceBase {
        private final FakeId id;
        private final String localName;

        protected FakeSourceBase(final FakeId id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public FakeId getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }
    }

    public static final class FakeArtMeshSource extends FakeSourceBase {
        public FakeArtMeshSource(final FakeId id, final String name) {
            super(id, name);
        }
    }

    public static final class FakePartSource extends FakeSourceBase {
        public FakePartSource(final FakeId id, final String localName) {
            super(id, localName);
        }
    }

    public static final class FakePropertyUndo {
        private final String propertyName;
        private final Object object;
        private final Object previous;
        private final Object post;

        public FakePropertyUndo(
                final String propertyName, final Object object, final Object previous, final Object post) {
            this.propertyName = propertyName;
            this.object = object;
            this.previous = previous;
            this.post = post;
        }

        public String getPropertyName() {
            return propertyName;
        }

        public Object getObject() {
            return object;
        }

        public Object getPreviousValue() {
            return previous;
        }

        public Object getPostValue() {
            return post;
        }
    }
}
