package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link DirectControllableSourceUndoDecoder} covering all 7 concrete
 * {@code ACParameterControllableSource} subtypes, {@code id}/{@code locked}/{@code visible}/{@code name}
 * field-level diffing, {@code redo == null} live-target fallback, and {@code PARTIAL} degradation
 * when {@code mayReadLiveTarget} is {@code false}.
 */
class DirectControllableSourceUndoDecoderTest {

    @Test
    void decodesLockedVisibleAndNameChangesAcrossAllSevenControllableSubtypes() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakePart("Part1", "Hair", true, false),
                new FakePart("Part1", "Hair", true, true),
                new FakePart("Part1", "Hair", false, false),
                new FakePart("Part1", "FrontHair", true, false),
                "PART",
                CubismOperation.UPDATE_PART_PROPERTIES,
                CubismOperation.UPDATE_PART_PROPERTIES,
                CubismOperation.SET_PART_NAME);

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakeArtMesh("ArtMesh1", "Face", true, false),
                new FakeArtMesh("ArtMesh1", "Face", true, true),
                new FakeArtMesh("ArtMesh1", "Face", false, false),
                new FakeArtMesh("ArtMesh1", "FaceRenamed", true, false),
                "ART_MESH",
                CubismOperation.SET_DRAWABLE_LOCKED,
                CubismOperation.SET_DRAWABLE_VISIBLE,
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES);

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakeArtPath("ArtPath1", "Line", true, false),
                new FakeArtPath("ArtPath1", "Line", true, true),
                new FakeArtPath("ArtPath1", "Line", false, false),
                new FakeArtPath("ArtPath1", "Outline", true, false),
                "ART_PATH",
                CubismOperation.SET_ART_PATH_LOCKED,
                CubismOperation.SET_ART_PATH_VISIBLE,
                CubismOperation.SET_ART_PATH_NAME);

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakeAlias("Alias1", "EyeAlias", true, false),
                new FakeAlias("Alias1", "EyeAlias", true, true),
                new FakeAlias("Alias1", "EyeAlias", false, false),
                new FakeAlias("Alias1", "EyeAlias2", true, false),
                "ALIAS",
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                CubismOperation.UPDATE_ALIAS_PROPERTIES);

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakeWarpDeformer("Warp1", "HeadWarp", true, false),
                new FakeWarpDeformer("Warp1", "HeadWarp", true, true),
                new FakeWarpDeformer("Warp1", "HeadWarp", false, false),
                new FakeWarpDeformer("Warp1", "HeadWarp2", true, false),
                "WARP_DEFORMER",
                CubismOperation.SET_DEFORMER_LOCKED,
                CubismOperation.SET_DEFORMER_VISIBLE,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakeRotationDeformer("Rot1", "NeckRot", true, false),
                new FakeRotationDeformer("Rot1", "NeckRot", true, true),
                new FakeRotationDeformer("Rot1", "NeckRot", false, false),
                new FakeRotationDeformer("Rot1", "NeckRot2", true, false),
                "ROTATION_DEFORMER",
                CubismOperation.SET_DEFORMER_LOCKED,
                CubismOperation.SET_DEFORMER_VISIBLE,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        assertSubtypeDiffs(
                registry,
                resolver,
                new FakeGlue("Glue1", "JawGlue", true, false),
                new FakeGlue("Glue1", "JawGlue", true, true),
                new FakeGlue("Glue1", "JawGlue", false, false),
                new FakeGlue("Glue1", "JawGlue2", true, false),
                "GLUE",
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                CubismOperation.UPDATE_GLUE_PROPERTIES);
    }

    @Test
    void decodesIdOnlyChangesAcrossAllSevenControllableSubtypesWithRedoAndLiveTarget() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakePart("Part1", "Hair", true, false),
                new FakePart("Part2", "Hair", true, false),
                "PART",
                CubismOperation.UPDATE_PART_PROPERTIES);

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakeArtMesh("ArtMesh1", "Face", true, false),
                new FakeArtMesh("ArtMesh2", "Face", true, false),
                "ART_MESH",
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES);

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakeArtPath("ArtPath1", "Line", true, false),
                new FakeArtPath("ArtPath2", "Line", true, false),
                "ART_PATH",
                CubismOperation.SET_ART_PATH_ID);

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakeAlias("Alias1", "EyeAlias", true, false),
                new FakeAlias("Alias2", "EyeAlias", true, false),
                "ALIAS",
                CubismOperation.UPDATE_ALIAS_PROPERTIES);

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakeWarpDeformer("Warp1", "HeadWarp", true, false),
                new FakeWarpDeformer("Warp2", "HeadWarp", true, false),
                "WARP_DEFORMER",
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakeRotationDeformer("Rot1", "NeckRot", true, false),
                new FakeRotationDeformer("Rot2", "NeckRot", true, false),
                "ROTATION_DEFORMER",
                CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        assertIdOnlyDiffs(
                registry,
                resolver,
                new FakeGlue("Glue1", "JawGlue", true, false),
                new FakeGlue("Glue2", "JawGlue", true, false),
                "GLUE",
                CubismOperation.UPDATE_GLUE_PROPERTIES);
    }

    @Test
    void skipsIdDiffWhenUndoOrPostIdIsEmpty() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FakePart missingUndoId = new FakePart("", "Hair", true, false);
        final FakePart liveTarget = new FakePart("Part2", "Hair", true, false);
        final NativeHistoryDecodeResult result = registry.decode(
                resolver,
                new SimpleEntry("convert part id of model", liveTarget, missingUndoId, null),
                "convert part id of model",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, result.outcome());
        assertEquals("history.detail.unchanged-basic-data", result.diagnosticId());
    }

    @Test
    void fallsBackToLiveTargetWhenRedoIsNullAndLivePostStateIsAllowed() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FakeArtMesh undoSnapshot = new FakeArtMesh("ArtMesh1", "Face", true, false);
        final FakeArtMesh liveTarget = new FakeArtMesh("ArtMesh1", "Face", true, true);
        final SimpleEntry entry = new SimpleEntry("Lock", liveTarget, undoSnapshot, null);

        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, "Lock", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ART_MESH", detail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(Optional.of("locked"), change.property());
        assertEquals(Optional.of(HistoryVocabulary.encodeBoolean(false)), change.before());
        assertEquals(Optional.of(HistoryVocabulary.encodeBoolean(true)), change.after());
        assertEquals(
                CubismOperation.SET_DRAWABLE_LOCKED,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void degradesToPartialWhenRedoIsNullAndLiveTargetCannotBeRead() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FakeWarpDeformer undoSnapshot = new FakeWarpDeformer("Warp1", "HeadWarp", true, false);
        final FakeWarpDeformer liveTarget = new FakeWarpDeformer("Warp1", "HeadWarp", false, true);
        final SimpleEntry entry = new SimpleEntry("Hide", liveTarget, undoSnapshot, null);

        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, "Hide", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(1, detail.targets().size());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals(Optional.of("Warp1"), detail.targets().get(0).id());
        assertEquals(Optional.of("HeadWarp"), detail.targets().get(0).displayName());
        assertTrue(detail.changes().isEmpty());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), detail.degradationCode());
    }

    @Test
    void returnsNoChangeWhenFieldsAreUnchangedAndUnsupportedWhenRedoTypeMismatches() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FakePart before = new FakePart("Part1", "Hair", true, false);
        final FakePart same = new FakePart("Part1", "Hair", true, false);
        final NativeHistoryDecodeResult unchanged =
                registry.decode(resolver, new SimpleEntry("Noop", before, before, same), "Noop", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, unchanged.outcome());
        assertEquals("history.detail.unchanged-basic-data", unchanged.diagnosticId());

        final FakeArtMesh wrongRedo = new FakeArtMesh("ArtMesh1", "Face", true, true);
        final NativeHistoryDecodeResult mismatch =
                registry.decode(resolver, new SimpleEntry("BadRedo", before, before, wrongRedo), "BadRedo", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, mismatch.outcome());
        assertEquals("history.detail.value-unsupported", mismatch.diagnosticId());
    }

    @Test
    void encodesEmptyNameTransitionsAsUnsetAndFailsClosedOnControlChars() {
        final VerifiedMemberResolver resolver = buildResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final String unset = HistoryVocabulary.encodeValueToken("UNSET");

        // "" -> "NewName"
        final FakePart emptyBefore = new FakePart("Part1", "", true, false);
        final FakePart namedAfter = new FakePart("Part1", "NewName", true, false);
        final HistoryEntryDetail setNameDetail =
                decodeOk(registry, resolver, new SimpleEntry("Rename", namedAfter, emptyBefore, namedAfter), "Rename");
        assertEquals(HistoryAction.DetailLevel.FULL, setNameDetail.detailLevel());
        assertEquals(1, setNameDetail.changes().size());
        assertEquals(Optional.of("name"), setNameDetail.changes().get(0).property());
        assertEquals(Optional.of(unset), setNameDetail.changes().get(0).before());
        assertEquals(Optional.of("NewName"), setNameDetail.changes().get(0).after());

        // "   " -> "NewName" and null -> "NewName"
        final FakeArtMesh blankBefore = new FakeArtMesh("ArtMesh1", "   ", true, false);
        final FakeArtMesh meshNamed = new FakeArtMesh("ArtMesh1", "Face", true, false);
        final HistoryEntryDetail blankDetail =
                decodeOk(registry, resolver, new SimpleEntry("Rename", meshNamed, blankBefore, meshNamed), "Rename");
        assertEquals(HistoryAction.DetailLevel.FULL, blankDetail.detailLevel());
        assertEquals(Optional.of(unset), blankDetail.changes().get(0).before());
        assertEquals(Optional.of("Face"), blankDetail.changes().get(0).after());

        final FakeArtMesh nullBefore = new FakeArtMesh("ArtMesh1", null, true, false);
        final HistoryEntryDetail nullDetail =
                decodeOk(registry, resolver, new SimpleEntry("Rename", meshNamed, nullBefore, meshNamed), "Rename");
        assertEquals(HistoryAction.DetailLevel.FULL, nullDetail.detailLevel());
        assertEquals(Optional.of(unset), nullDetail.changes().get(0).before());
        assertEquals(Optional.of("Face"), nullDetail.changes().get(0).after());

        // "OldName" -> "" and "OldName" -> null
        final FakePart oldNamed = new FakePart("Part1", "OldName", true, false);
        final FakePart clearedAfter = new FakePart("Part1", "", true, false);
        final HistoryEntryDetail clearedDetail = decodeOk(
                registry, resolver, new SimpleEntry("Clear Name", clearedAfter, oldNamed, clearedAfter), "Clear Name");
        assertEquals(HistoryAction.DetailLevel.FULL, clearedDetail.detailLevel());
        assertEquals(Optional.of("OldName"), clearedDetail.changes().get(0).before());
        assertEquals(Optional.of(unset), clearedDetail.changes().get(0).after());

        final FakePart nullAfter = new FakePart("Part1", null, true, false);
        final HistoryEntryDetail nullClearedDetail = decodeOk(
                registry, resolver, new SimpleEntry("Clear Name", nullAfter, oldNamed, nullAfter), "Clear Name");
        assertEquals(HistoryAction.DetailLevel.FULL, nullClearedDetail.detailLevel());
        assertEquals(Optional.of("OldName"), nullClearedDetail.changes().get(0).before());
        assertEquals(Optional.of(unset), nullClearedDetail.changes().get(0).after());

        // Both empty -> NO_CHANGE
        final NativeHistoryDecodeResult bothEmpty = registry.decode(
                resolver, new SimpleEntry("Noop", clearedAfter, nullAfter, clearedAfter), "Noop", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, bothEmpty.outcome());
        assertEquals("history.detail.unchanged-basic-data", bothEmpty.diagnosticId());

        // Control character -> fail-closed skip (NO_CHANGE)
        final FakePart controlName = new FakePart("Part1", "bad\u0000name", true, false);
        final NativeHistoryDecodeResult controlResult = registry.decode(
                resolver, new SimpleEntry("BadName", controlName, oldNamed, controlName), "BadName", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, controlResult.outcome());

        // Multi-field edit keeps cleared name alongside locked change
        final FakePart multiAfter = new FakePart("Part1", "", true, true);
        final HistoryEntryDetail multiDetail =
                decodeOk(registry, resolver, new SimpleEntry("Edit", multiAfter, oldNamed, multiAfter), "Edit");
        assertEquals(HistoryAction.DetailLevel.FULL, multiDetail.detailLevel());
        assertEquals(2, multiDetail.changes().size());
        assertEquals(Optional.of("name"), multiDetail.changes().get(0).property());
        assertEquals(Optional.of("OldName"), multiDetail.changes().get(0).before());
        assertEquals(Optional.of(unset), multiDetail.changes().get(0).after());
        assertEquals(Optional.of("locked"), multiDetail.changes().get(1).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                multiDetail.changes().get(1).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                multiDetail.changes().get(1).after());
    }

    private static void assertSubtypeDiffs(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final FakeControllable before,
            final FakeControllable afterLocked,
            final FakeControllable afterVisible,
            final FakeControllable afterName,
            final String expectedType,
            final CubismOperation lockedOp,
            final CubismOperation visibleOp,
            final CubismOperation nameOp) {
        final HistoryEntryDetail lockDetail =
                decodeOk(registry, resolver, new SimpleEntry("Lock", afterLocked, before, afterLocked), "Lock");
        assertEquals(expectedType, lockDetail.targets().get(0).type());
        assertEquals(Optional.of("locked"), lockDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                lockDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                lockDetail.changes().get(0).after());
        assertEquals(lockedOp, NativeHistoryOperations.resolve(lockDetail).operation());

        final HistoryEntryDetail visDetail =
                decodeOk(registry, resolver, new SimpleEntry("Visible", afterVisible, before, afterVisible), "Visible");
        assertEquals(expectedType, visDetail.targets().get(0).type());
        assertEquals(Optional.of("visible"), visDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                visDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                visDetail.changes().get(0).after());
        assertEquals(visibleOp, NativeHistoryOperations.resolve(visDetail).operation());

        final HistoryEntryDetail nameDetail =
                decodeOk(registry, resolver, new SimpleEntry("Rename", afterName, before, afterName), "Rename");
        assertEquals(expectedType, nameDetail.targets().get(0).type());
        assertEquals(Optional.of("name"), nameDetail.changes().get(0).property());
        assertEquals(
                Optional.of(before.localName()), nameDetail.changes().get(0).before());
        assertEquals(
                Optional.of(afterName.localName()), nameDetail.changes().get(0).after());
        assertEquals(nameOp, NativeHistoryOperations.resolve(nameDetail).operation());
    }

    private static void assertIdOnlyDiffs(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final FakeControllable before,
            final FakeControllable afterId,
            final String expectedType,
            final CubismOperation expectedOp) {
        final String beforeId = before.id().value();
        final String newId = afterId.id().value();

        final HistoryEntryDetail redoDetail =
                decodeOk(registry, resolver, new SimpleEntry("Convert ID", afterId, before, afterId), "Convert ID");
        assertEquals(HistoryAction.DetailLevel.FULL, redoDetail.detailLevel());
        assertEquals(expectedType, redoDetail.targets().get(0).type());
        assertEquals(Optional.of(newId), redoDetail.targets().get(0).id());
        assertEquals(1, redoDetail.changes().size());
        assertEquals(Optional.of("id"), redoDetail.changes().get(0).property());
        assertEquals(Optional.of(beforeId), redoDetail.changes().get(0).before());
        assertEquals(Optional.of(newId), redoDetail.changes().get(0).after());
        assertEquals(expectedOp, NativeHistoryOperations.resolve(redoDetail).operation());

        final NativeHistoryDecodeResult liveResult = registry.decode(
                resolver,
                new SimpleEntry("convert part id of model", afterId, before, null),
                "convert part id of model",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, liveResult.outcome());
        final HistoryEntryDetail liveDetail = liveResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, liveDetail.detailLevel());
        assertEquals(expectedType, liveDetail.targets().get(0).type());
        assertEquals(Optional.of(newId), liveDetail.targets().get(0).id());
        assertEquals(1, liveDetail.changes().size());
        assertEquals(Optional.of("id"), liveDetail.changes().get(0).property());
        assertEquals(Optional.of(beforeId), liveDetail.changes().get(0).before());
        assertEquals(Optional.of(newId), liveDetail.changes().get(0).after());
        assertEquals(expectedOp, NativeHistoryOperations.resolve(liveDetail).operation());
    }

    private static HistoryEntryDetail decodeOk(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label) {
        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, label, false);
        assertEquals(
                NativeHistoryDecodeResult.Outcome.DECODED,
                result.outcome(),
                "Expected DECODED for " + label + " but got " + result.outcome() + " (" + result.diagnosticId() + ")");
        return result.detail().orElseThrow();
    }

    private static VerifiedMemberResolver buildResolver() {
        final List<StaticSelector> selectors = List.of(
                cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                method("cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)),
                cls("cubism.editor-model.part-source.class", FakePart.class),
                method("cubism.editor-model.part-source.id", FakePart.class, "partId", desc(FakePartId.class)),
                method("cubism.editor-model.part-id.value", FakePartId.class, "value", desc(String.class)),
                cls("cubism.editor-model.art-mesh-source.class", FakeArtMesh.class),
                cls("cubism.editor-model.art-path-source.class", FakeArtPath.class),
                cls("cubism.editor-model.alias-source.class", FakeAlias.class),
                cls("cubism.editor-model.warp-source.class", FakeWarpDeformer.class),
                cls("cubism.editor-model.rotation-source.class", FakeRotationDeformer.class),
                cls("cubism.editor-model.glue-source.class", FakeGlue.class),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        FakeControllable.class,
                        "id",
                        desc(FakeId.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        FakeControllable.class,
                        "localName",
                        desc(String.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.visible",
                        FakeControllable.class,
                        "visible",
                        "()Z"),
                method(
                        "cubism.editor-model.parameter-controllable-source.locked",
                        FakeControllable.class,
                        "locked",
                        "()Z"),
                method("cubism.editor-model.id.value", FakeId.class, "value", desc(String.class)));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                DirectControllableSourceUndoDecoderTest.class.getClassLoader());
    }

    private static StaticSelector cls(final String alias, final Class<?> type) {
        return StaticSelector.classSelector("m." + alias, alias, internal(type));
    }

    public static final class SimpleEntry {
        private final String label;
        private final Object target;
        private final Object undo;
        private final Object redo;

        public SimpleEntry(final String label, final Object target, final Object undo, final Object redo) {
            this.label = label;
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public String label() {
            return label;
        }

        public Object target() {
            return target;
        }

        public Object undo() {
            return undo;
        }

        public Object redo() {
            return redo;
        }
    }

    public static final class FakeId {
        private final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakePartId {
        private final String value;

        public FakePartId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public abstract static class FakeControllable {
        private final FakeId id;
        private final String localName;
        private final boolean visible;
        private final boolean locked;

        protected FakeControllable(
                final String id, final String localName, final boolean visible, final boolean locked) {
            this.id = new FakeId(id);
            this.localName = localName;
            this.visible = visible;
            this.locked = locked;
        }

        public FakeId id() {
            return id;
        }

        public String localName() {
            return localName;
        }

        public boolean visible() {
            return visible;
        }

        public boolean locked() {
            return locked;
        }

        @Override
        public String toString() {
            throw new AssertionError("Decoder must never invoke Object.toString() on host objects");
        }
    }

    public static final class FakePart extends FakeControllable {
        private final FakePartId partId;

        public FakePart(final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
            this.partId = new FakePartId(id);
        }

        public FakePartId partId() {
            return partId;
        }
    }

    public static final class FakeArtMesh extends FakeControllable {
        public FakeArtMesh(final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
        }
    }

    public static final class FakeArtPath extends FakeControllable {
        public FakeArtPath(final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
        }
    }

    public static final class FakeAlias extends FakeControllable {
        public FakeAlias(final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
        }
    }

    public static final class FakeWarpDeformer extends FakeControllable {
        public FakeWarpDeformer(final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
        }
    }

    public static final class FakeRotationDeformer extends FakeControllable {
        public FakeRotationDeformer(
                final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
        }
    }

    public static final class FakeGlue extends FakeControllable {
        public FakeGlue(final String id, final String localName, final boolean visible, final boolean locked) {
            super(id, localName, visible, locked);
        }
    }
}
