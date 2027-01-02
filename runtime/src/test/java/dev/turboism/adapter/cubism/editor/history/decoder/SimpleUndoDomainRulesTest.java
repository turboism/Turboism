package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the 4 declarative {@code SimpleUndo} domain target rules:
 * {@code CParameterSet}, {@code AObjectParamCtrlPoint} (including both concrete subtypes and
 * 5.0–5.1 fail-closed gating), {@code ABinder} (all 5 concrete subtypes),
 * {@code SelectedIdsOfComboBox}, and {@code TrackIdsOfComboBox}.
 */
class SimpleUndoDomainRulesTest {

    @Test
    void decodesParameterSetWithSummaryTokensAndManageParametersOperation() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FakeParameterSet before = new FakeParameterSet(List.of("ParamAngleX"), 3);
        final FakeParameterSet after = new FakeParameterSet(List.of("ParamAngleX", "ParamAngleY"), 4);

        final HistoryEntryDetail detail = decodeOk(
                registry, resolver, new SimpleEntry("Edit parameters", after, before, after), "Edit parameters");
        assertEquals("PARAMETER_SET", detail.targets().get(0).type());
        assertEquals(Optional.of("parameter-set"), detail.targets().get(0).id());
        assertEquals("parameterSet", detail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_PARAMETERS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                                HistoryVocabulary.encodeValueToken("DOMAIN_UPDATE_VERSION", "3"))),
                detail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_PARAMETERS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                                HistoryVocabulary.encodeValueToken("DOMAIN_UPDATE_VERSION", "4"))),
                detail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.MANAGE_PARAMETERS,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void decodesParamCtrlPointSubtypesAndFailsClosedOnPre52Versions() {
        final VerifiedMemberResolver resolver52 = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // Subtype 1: ArtMeshParamCtrlPoint
        final FakeArtMeshParamCtrlPoint artBefore =
                new FakeArtMeshParamCtrlPoint(new GuidValue("pt-guid-1"), "EyePt", new IdValue("ArtMesh1"));
        final FakeArtMeshParamCtrlPoint artAfter =
                new FakeArtMeshParamCtrlPoint(new GuidValue("pt-guid-1"), "EyePtRenamed", new IdValue("ArtMesh2"));
        final HistoryEntryDetail artDetail = decodeOk(
                registry,
                resolver52,
                new SimpleEntry("Edit ctrl point", artAfter, artBefore, artAfter),
                "Edit ctrl point");
        assertEquals("PARAMETER_CONTROLLER_POINT", artDetail.targets().get(0).type());
        assertEquals(Optional.of("pt-guid-1"), artDetail.targets().get(0).id());
        assertEquals(Optional.of("EyePtRenamed"), artDetail.targets().get(0).displayName());
        assertEquals("controllerPoint", artDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_NAME", "EyePt"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_OWNER_OBJECT_ID", "ArtMesh1"))),
                artDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_NAME", "EyePtRenamed"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_OWNER_OBJECT_ID", "ArtMesh2"))),
                artDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                NativeHistoryOperations.resolve(artDetail).operation());

        // Subtype 2: InstantDragEditPoint
        final FakeInstantDragEditPoint dragBefore =
                new FakeInstantDragEditPoint(new GuidValue("pt-guid-2"), "DragPt", new IdValue("Warp1"));
        final FakeInstantDragEditPoint dragAfter =
                new FakeInstantDragEditPoint(new GuidValue("pt-guid-2"), "DragPt2", new IdValue("Warp1"));
        final HistoryEntryDetail dragDetail = decodeOk(
                registry,
                resolver52,
                new SimpleEntry("Edit drag point", dragAfter, dragBefore, dragAfter),
                "Edit drag point");
        assertEquals("PARAMETER_CONTROLLER_POINT", dragDetail.targets().get(0).type());
        assertEquals(Optional.of("pt-guid-2"), dragDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                NativeHistoryOperations.resolve(dragDetail).operation());

        // Pre-5.2.00 resolver without PARAMETER_CONTROLLER aliases must fail closed cleanly
        final VerifiedMemberResolver resolver50 = buildResolver(false);
        final NativeHistoryDecodeResult unmapped = registry.decode(
                resolver50, new SimpleEntry("Edit ctrl point", artAfter, artBefore, artAfter), "Edit ctrl point");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unmapped.outcome());
        assertEquals("history.semantic-operation-unmapped", unmapped.diagnosticId());
    }

    @Test
    void decodesAllFiveBinderSubtypesWithRefPointCountAndEditorUiOperation() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final List<AbstractBinder> beforeInstances = List.of(
                new BinderSubtypeA(new ArrayList<>(List.of("p1"))),
                new BinderSubtypeB(new ArrayList<>(List.of("p1"))),
                new BinderSubtypeC(new ArrayList<>(List.of("p1"))),
                new BinderSubtypeD(new ArrayList<>(List.of("p1"))),
                new BinderSubtypeE(new ArrayList<>(List.of("p1"))));
        final List<AbstractBinder> afterInstances = List.of(
                new BinderSubtypeA(new ArrayList<>(List.of("p1", "p2"))),
                new BinderSubtypeB(new ArrayList<>(List.of("p1", "p2"))),
                new BinderSubtypeC(new ArrayList<>(List.of("p1", "p2"))),
                new BinderSubtypeD(new ArrayList<>(List.of("p1", "p2"))),
                new BinderSubtypeE(new ArrayList<>(List.of("p1", "p2"))));

        for (int i = 0; i < beforeInstances.size(); i++) {
            final AbstractBinder before = beforeInstances.get(i);
            final AbstractBinder after = afterInstances.get(i);
            final HistoryEntryDetail detail = decodeOk(
                    registry, resolver, new SimpleEntry("Transform handle", after, before, after), "Transform handle");
            assertEquals("TEMPORARY_TRANSFORM_HANDLE", detail.targets().get(0).type());
            assertEquals(
                    Optional.of("temporary-transform-handle"),
                    detail.targets().get(0).id());
            assertEquals("transformHandle", detail.changes().get(0).property().orElseThrow());
            assertEquals(
                    HistoryVocabulary.encodeValueToken(
                            "DOMAIN_REF_POINTS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                    detail.changes().get(0).before().orElseThrow());
            assertEquals(
                    HistoryVocabulary.encodeValueToken(
                            "DOMAIN_REF_POINTS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                    detail.changes().get(0).after().orElseThrow());
            assertEquals(
                    CubismOperation.UPDATE_EDITOR_UI_STATE,
                    NativeHistoryOperations.resolve(detail).operation());
        }
    }

    @Test
    void decodesMotionSyncSelectedIdsAndTrackIdsComboBoxes() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final FakeSelectedIdsComboBox selBefore = new FakeSelectedIdsComboBox("src-1", "type-a", "preset-1", "audio-1");
        final FakeSelectedIdsComboBox selAfter = new FakeSelectedIdsComboBox("src-2", "type-b", "preset-2", "audio-2");
        final HistoryEntryDetail selDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("MotionSync combo", selAfter, selBefore, selAfter),
                "MotionSync combo");
        assertEquals("MOTION_SYNC", selDetail.targets().get(0).type());
        assertEquals(
                Optional.of("motion-sync-selected-ids"),
                selDetail.targets().get(0).id());
        assertEquals(
                "motionSyncSelectedIds", selDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_SOURCE_ID", "src-1"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_TYPE_ID", "type-a"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_PRESET_ID", "preset-1"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_AUDIO_ID", "audio-1"))),
                selDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_SOURCE_ID", "src-2"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_TYPE_ID", "type-b"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_PRESET_ID", "preset-2"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_AUDIO_ID", "audio-2"))),
                selDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.REPLACE_MOTION_SYNC_SETTINGS,
                NativeHistoryOperations.resolve(selDetail).operation());

        final FakeTrackIdsComboBox trkBefore = new FakeTrackIdsComboBox("model-track-1", "sound-track-1");
        final FakeTrackIdsComboBox trkAfter = new FakeTrackIdsComboBox("model-track-2", "sound-track-2");
        final HistoryEntryDetail trkDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("MotionSync tracks", trkAfter, trkBefore, trkAfter),
                "MotionSync tracks");
        assertEquals("MOTION_SYNC", trkDetail.targets().get(0).type());
        assertEquals(
                Optional.of("motion-sync-track-ids"), trkDetail.targets().get(0).id());
        assertEquals("motionSyncTrackIds", trkDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_MODEL_TRACK_ID", "model-track-1"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_SOUND_TRACK_ID", "sound-track-1"))),
                trkDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_MODEL_TRACK_ID", "model-track-2"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_SOUND_TRACK_ID", "sound-track-2"))),
                trkDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.REPLACE_MOTION_SYNC_SETTINGS,
                NativeHistoryOperations.resolve(trkDetail).operation());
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
        assertTrue(result.detail().isPresent());
        return result.detail().orElseThrow();
    }

    private static VerifiedMemberResolver buildResolver(final boolean includeParamController) {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                method("cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)),
                method("cubism.editor-model.guid.value", GuidValue.class, "uuid", desc(String.class)),
                method("cubism.editor-model.id.value", IdValue.class, "id", desc(String.class)),
                // CParameterSet
                cls("cubism.editor-model.parameter-set.class", FakeParameterSet.class),
                method(
                        "cubism.editor-model.parameter-set.parameters",
                        FakeParameterSet.class,
                        "parameters",
                        desc(List.class)),
                method(
                        "cubism.editor-model.parameter-set.update-version",
                        FakeParameterSet.class,
                        "updateVersion",
                        "()I"),
                // ABinder
                cls("cubism.editor-model.temporary-handler-binder.class", AbstractBinder.class),
                method(
                        "cubism.editor-model.temporary-handler-binder.ref-points",
                        AbstractBinder.class,
                        "refPoints",
                        desc(ArrayList.class)),
                // MOTION_SYNC_EXTENDED (existing + new)
                cls("cubism.editor-model.motion-sync-preset-manager.class", UnusedDummy.class),
                method(
                        "cubism.editor-model.motion-sync-preset-manager.existed-preset-names",
                        UnusedDummy.class,
                        "list",
                        desc(List.class)),
                method(
                        "cubism.editor-model.motion-sync-preset-manager.has-customized-presets",
                        UnusedDummy.class,
                        "flag",
                        "()Z"),
                cls("cubism.editor-model.motion-sync-post-proc.class", UnusedDummy.class),
                method("cubism.editor-model.motion-sync-post-proc.blend-percentage", UnusedDummy.class, "flt", "()F"),
                method("cubism.editor-model.motion-sync-post-proc.smooth-amount", UnusedDummy.class, "flt", "()F"),
                method("cubism.editor-model.motion-sync-post-proc.sample-rate", UnusedDummy.class, "num", "()I"),
                cls("cubism.editor-model.motion-sync-bake-setting.class", UnusedDummy.class),
                method("cubism.editor-model.motion-sync-bake-setting.making-curve", UnusedDummy.class, "flag", "()Z"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.adjust-tracks-len",
                        UnusedDummy.class,
                        "flag",
                        "()Z"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.audio-level-limit",
                        UnusedDummy.class,
                        "flt",
                        "()F"),
                method("cubism.editor-model.motion-sync-bake-setting.mic-input", UnusedDummy.class, "flag", "()Z"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.audio-level-effect-ratio",
                        UnusedDummy.class,
                        "flt",
                        "()F"),
                cls("cubism.editor-model.motion-sync-temp-setting-info.class", UnusedDummy.class),
                method(
                        "cubism.editor-model.motion-sync-temp-setting-info.track-id",
                        UnusedDummy.class,
                        "guid",
                        desc(GuidValue.class)),
                method(
                        "cubism.editor-model.motion-sync-temp-setting-info.setting-id",
                        UnusedDummy.class,
                        "idVal",
                        desc(IdValue.class)),
                method("cubism.editor-model.motion-sync-temp-setting-info.temporary", UnusedDummy.class, "flag", "()Z"),
                cls("cubism.editor-model.motion-sync-selected-ids.class", FakeSelectedIdsComboBox.class),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.source-id",
                        FakeSelectedIdsComboBox.class,
                        "sourceId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.type-id",
                        FakeSelectedIdsComboBox.class,
                        "typeId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.preset-id",
                        FakeSelectedIdsComboBox.class,
                        "presetId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.audio-id",
                        FakeSelectedIdsComboBox.class,
                        "audioId",
                        desc(String.class)),
                cls("cubism.editor-model.motion-sync-track-ids.class", FakeTrackIdsComboBox.class),
                method(
                        "cubism.editor-model.motion-sync-track-ids.model-track-id",
                        FakeTrackIdsComboBox.class,
                        "modelTrackId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-track-ids.sound-track-id",
                        FakeTrackIdsComboBox.class,
                        "soundTrackId",
                        desc(String.class))));

        if (includeParamController) {
            selectors.addAll(List.of(
                    cls("cubism.editor-model.param-ctrl-marker.class", UnusedDummy.class),
                    method(
                            "cubism.editor-model.param-ctrl-marker.guid",
                            UnusedDummy.class,
                            "guid",
                            desc(GuidValue.class)),
                    method("cubism.editor-model.param-ctrl-marker.name", UnusedDummy.class, "str", desc(String.class)),
                    method("cubism.editor-model.param-ctrl-marker.stand-alone", UnusedDummy.class, "flag", "()Z"),
                    method(
                            "cubism.editor-model.param-ctrl-marker.control-param-ids",
                            UnusedDummy.class,
                            "list",
                            desc(List.class)),
                    method(
                            "cubism.editor-model.param-ctrl-marker.point-guids",
                            UnusedDummy.class,
                            "list",
                            desc(List.class)),
                    cls("cubism.editor-model.param-ctrl-point.class", AbstractParamCtrlPoint.class),
                    method(
                            "cubism.editor-model.param-ctrl-point.guid",
                            AbstractParamCtrlPoint.class,
                            "guid",
                            desc(GuidValue.class)),
                    StaticSelector.method(
                            "m.cubism.editor-model.param-ctrl-point.name",
                            "cubism.editor-model.param-ctrl-point.name",
                            internal(AbstractParamCtrlPoint.class),
                            "name",
                            desc(String.class),
                            StaticSelector.ACCESS_PROTECTED),
                    method(
                            "cubism.editor-model.param-ctrl-point.owner-object-id",
                            AbstractParamCtrlPoint.class,
                            "ownerObjectId",
                            desc(IdValue.class)),
                    cls("cubism.editor-model.param-ctrl-calc-order-set.class", UnusedDummy.class),
                    method(
                            "cubism.editor-model.param-ctrl-calc-order-set.list",
                            UnusedDummy.class,
                            "list",
                            desc(List.class)),
                    cls("cubism.editor-model.param-ctrl-target-assessor.class", UnusedDummy.class),
                    method(
                            "cubism.editor-model.param-ctrl-target-assessor.owner-marker-guid",
                            UnusedDummy.class,
                            "guid",
                            desc(GuidValue.class)),
                    method(
                            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
                            UnusedDummy.class,
                            "guid",
                            desc(GuidValue.class)),
                    method(
                            "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
                            UnusedDummy.class,
                            "guid",
                            desc(GuidValue.class))));
        }

        return TestVerifiedResolvers.create(
                includeParamController ? "5.3.05" : "5.1.03",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                SimpleUndoDomainRulesTest.class.getClassLoader());
    }

    private static StaticSelector cls(final String alias, final Class<?> type) {
        return StaticSelector.classSelector("m." + alias, alias, internal(type));
    }

    public abstract static class NoToStringBase {
        @Override
        public String toString() {
            throw new AssertionError("Decoder must never invoke Object.toString() on host objects");
        }
    }

    public static final class UnusedDummy extends NoToStringBase {
        public List<?> list() {
            return List.of();
        }

        public boolean flag() {
            return false;
        }

        public float flt() {
            return 0f;
        }

        public int num() {
            return 0;
        }

        public String str() {
            return "";
        }

        public GuidValue guid() {
            return new GuidValue("");
        }

        public IdValue idVal() {
            return new IdValue("");
        }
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

    public static final class GuidValue extends NoToStringBase {
        private final String uuid;

        public GuidValue(final String uuid) {
            this.uuid = uuid;
        }

        public String uuid() {
            return uuid;
        }
    }

    public static final class IdValue extends NoToStringBase {
        private final String id;

        public IdValue(final String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public static final class FakeParameterSet extends NoToStringBase {
        private final List<String> parameters;
        private final int updateVersion;

        public FakeParameterSet(final List<String> parameters, final int updateVersion) {
            this.parameters = parameters;
            this.updateVersion = updateVersion;
        }

        public List<String> parameters() {
            return parameters;
        }

        public int updateVersion() {
            return updateVersion;
        }
    }

    public abstract static class AbstractParamCtrlPoint extends NoToStringBase {
        private final GuidValue guid;
        private final String name;
        private final IdValue ownerObjectId;

        protected AbstractParamCtrlPoint(final GuidValue guid, final String name, final IdValue ownerObjectId) {
            this.guid = guid;
            this.name = name;
            this.ownerObjectId = ownerObjectId;
        }

        public GuidValue guid() {
            return guid;
        }

        protected final String name() {
            return name;
        }

        public IdValue ownerObjectId() {
            return ownerObjectId;
        }
    }

    public static final class FakeArtMeshParamCtrlPoint extends AbstractParamCtrlPoint {
        public FakeArtMeshParamCtrlPoint(final GuidValue guid, final String name, final IdValue ownerObjectId) {
            super(guid, name, ownerObjectId);
        }
    }

    public static final class FakeInstantDragEditPoint extends AbstractParamCtrlPoint {
        public FakeInstantDragEditPoint(final GuidValue guid, final String name, final IdValue ownerObjectId) {
            super(guid, name, ownerObjectId);
        }
    }

    public abstract static class AbstractBinder extends NoToStringBase {
        private final ArrayList<String> refPoints;

        protected AbstractBinder(final ArrayList<String> refPoints) {
            this.refPoints = refPoints;
        }

        public ArrayList<String> refPoints() {
            return refPoints;
        }
    }

    public static final class BinderSubtypeA extends AbstractBinder {
        public BinderSubtypeA(final ArrayList<String> refPoints) {
            super(refPoints);
        }
    }

    public static final class BinderSubtypeB extends AbstractBinder {
        public BinderSubtypeB(final ArrayList<String> refPoints) {
            super(refPoints);
        }
    }

    public static final class BinderSubtypeC extends AbstractBinder {
        public BinderSubtypeC(final ArrayList<String> refPoints) {
            super(refPoints);
        }
    }

    public static final class BinderSubtypeD extends AbstractBinder {
        public BinderSubtypeD(final ArrayList<String> refPoints) {
            super(refPoints);
        }
    }

    public static final class BinderSubtypeE extends AbstractBinder {
        public BinderSubtypeE(final ArrayList<String> refPoints) {
            super(refPoints);
        }
    }

    public static final class FakeSelectedIdsComboBox extends NoToStringBase {
        private final String sourceId;
        private final String typeId;
        private final String presetId;
        private final String audioId;

        public FakeSelectedIdsComboBox(
                final String sourceId, final String typeId, final String presetId, final String audioId) {
            this.sourceId = sourceId;
            this.typeId = typeId;
            this.presetId = presetId;
            this.audioId = audioId;
        }

        public String sourceId() {
            return sourceId;
        }

        public String typeId() {
            return typeId;
        }

        public String presetId() {
            return presetId;
        }

        public String audioId() {
            return audioId;
        }
    }

    public static final class FakeTrackIdsComboBox extends NoToStringBase {
        private final String modelTrackId;
        private final String soundTrackId;

        public FakeTrackIdsComboBox(final String modelTrackId, final String soundTrackId) {
            this.modelTrackId = modelTrackId;
            this.soundTrackId = soundTrackId;
        }

        public String modelTrackId() {
            return modelTrackId;
        }

        public String soundTrackId() {
            return soundTrackId;
        }
    }
}
