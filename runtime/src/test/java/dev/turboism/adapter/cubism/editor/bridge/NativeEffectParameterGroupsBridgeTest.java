package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class NativeEffectParameterGroupsBridgeTest {

    @Test
    void readAndReplaceValidatesParametersAdmitsSimpleUndoAndUpdatesGroups() {
        final FakeHost host = new FakeHost();
        final FakeWriter writer = new FakeWriter();
        final VerifiedMemberResolver resolver = host.resolver();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, resolver, (s, l) -> {});

        final EffectParameterGroups initial =
                NativeEffectParameterGroupsBridge.read(resolver, (id, m) -> {}, "model-1", host.source, host.model);
        assertEquals(List.of(new ParameterId("ParamEyeLOpen")), initial.eyeBlinkParameterIds());
        assertEquals(List.of(), initial.lipSyncParameterIds());

        // Unknown parameter ID must be rejected BEFORE any mutation or Undo admission
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeEffectParameterGroupsBridge.replace(
                        resolver,
                        (id, m) -> {},
                        runtime,
                        "model-1",
                        host.source,
                        host.model,
                        new EffectParameterGroups.DocumentSpec(List.of(new ParameterId("ParamUnknown")), List.of())));
        assertEquals(0, writer.applyCount);

        // Valid replacement updates both groups and admits one SimpleUndo
        final EffectParameterGroups updated = NativeEffectParameterGroupsBridge.replace(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.source,
                host.model,
                new EffectParameterGroups.DocumentSpec(
                        List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                        List.of(new ParameterId("ParamMouthOpenY"))));
        assertEquals(1, writer.applyCount);
        assertEquals(1, writer.lastEdit.undos.size());
        assertEquals(1, host.effectGroups.updateCount);
        assertEquals(
                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                updated.eyeBlinkParameterIds());
        assertEquals(List.of(new ParameterId("ParamMouthOpenY")), updated.lipSyncParameterIds());
    }

    @Test
    void replaceFailsClosedWithoutAuthoringRuntime() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeEffectParameterGroupsBridge.replace(
                        resolver,
                        (id, m) -> {},
                        null,
                        "model-1",
                        host.source,
                        host.model,
                        new EffectParameterGroups.DocumentSpec(List.of(), List.of())));
    }

    private enum FakeEffectType {
        EYE_BLINK,
        LIPSYNC
    }

    private static final class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getGuid() {
            return value;
        }
    }

    private static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getId() {
            return value;
        }
    }

    private static final class FakeParamSource {
        final FakeGuid guid;

        FakeParamSource(final String guid) {
            this.guid = new FakeGuid(guid);
        }

        public FakeGuid getGuid() {
            return guid;
        }
    }

    private static final class FakeParam {
        final FakeId id;
        final FakeParamSource source;

        FakeParam(final String id, final String guid) {
            this.id = new FakeId(id);
            this.source = new FakeParamSource(guid);
        }

        public FakeId getId() {
            return id;
        }

        public FakeParamSource getSource() {
            return source;
        }
    }

    private static final class FakeParamSet {
        final List<FakeParam> params;

        FakeParamSet(final List<FakeParam> params) {
            this.params = params;
        }

        public List<FakeParam> getParameters() {
            return params;
        }
    }

    private static final class FakeModel {
        final FakeParamSet set;

        FakeModel(final FakeParamSet set) {
            this.set = set;
        }

        public FakeParamSet getParameterSet() {
            return set;
        }
    }

    private static final class FakeEffectGroups {
        final Map<FakeEffectType, List<FakeGuid>> groups = new EnumMap<>(FakeEffectType.class);
        int updateCount;

        FakeEffectGroups(final FakeGuid initialEye) {
            groups.put(FakeEffectType.EYE_BLINK, new ArrayList<>(List.of(initialEye)));
            groups.put(FakeEffectType.LIPSYNC, new ArrayList<>());
        }

        public List<FakeGuid> getGroup(final FakeEffectType type) {
            return List.copyOf(groups.getOrDefault(type, List.of()));
        }

        public void clear(final FakeEffectType type) {
            groups.computeIfAbsent(type, k -> new ArrayList<>()).clear();
        }

        public void addAll(final FakeEffectType type, final List<?> guids) {
            final List<FakeGuid> target = groups.computeIfAbsent(type, k -> new ArrayList<>());
            for (final Object g : guids) {
                target.add((FakeGuid) g);
            }
        }

        public void update() {
            updateCount++;
        }
    }

    private static final class FakeModelInfo {
        final FakeEffectGroups effectGroups;

        FakeModelInfo(final FakeEffectGroups effectGroups) {
            this.effectGroups = effectGroups;
        }

        public FakeEffectGroups getEffectParameterGroups() {
            return effectGroups;
        }
    }

    private static final class FakeModelSource {
        final FakeModelInfo info;

        FakeModelSource(final FakeModelInfo info) {
            this.info = info;
        }

        public FakeModelInfo getModelInfo() {
            return info;
        }
    }

    public static final class FakeSimpleUndo {
        final String label;
        final Object target;
        final Object copyParam;

        public FakeSimpleUndo(final String label, final Object target, final Object copyParam) {
            this.label = label;
            this.target = target;
            this.copyParam = copyParam;
        }

        public void addUndoListener(final Object listener) {}
    }

    public static final class FakeCompoundEdit {
        final List<Object> undos = new ArrayList<>();

        public boolean addEdit(final Object edit, final boolean merge) {
            undos.add(edit);
            return true;
        }
    }

    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    private static final class FakeWriter implements EditorAuthoringWriter {
        int applyCount;
        FakeCompoundEdit lastEdit;

        @Override
        public void apply(final EditorAuthoringWrite write) {
            applyCount++;
            lastEdit = new FakeCompoundEdit();
            final var contribution = write.contribution(() -> true);
            contribution.undoAdmission().admit(lastEdit, write.label());
            contribution.mutation().run();
            contribution.afterCommit().run();
        }
    }

    private static final class FakeHost {
        final FakeParam eyeL = new FakeParam("ParamEyeLOpen", "guid-eye-l");
        final FakeParam eyeR = new FakeParam("ParamEyeROpen", "guid-eye-r");
        final FakeParam mouth = new FakeParam("ParamMouthOpenY", "guid-mouth");
        final FakeModel model = new FakeModel(new FakeParamSet(List.of(eyeL, eyeR, mouth)));
        final FakeEffectGroups effectGroups = new FakeEffectGroups(eyeL.source.guid);
        final FakeModelSource source = new FakeModelSource(new FakeModelInfo(effectGroups));

        VerifiedMemberResolver resolver() {
            final List<StaticSelector> selectors = List.of(
                    method(
                            "cubism.editor-model.model-source.model-info",
                            FakeModelSource.class,
                            "getModelInfo",
                            "()L" + internal(FakeModelInfo.class) + ";"),
                    method(
                            "cubism.editor-model.model-info.effect-parameter-groups",
                            FakeModelInfo.class,
                            "getEffectParameterGroups",
                            "()L" + internal(FakeEffectGroups.class) + ";"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.effect-parameter-groups.class", internal(FakeEffectGroups.class)),
                    method(
                            "cubism.editor-model.effect-parameter-groups.get-group",
                            FakeEffectGroups.class,
                            "getGroup",
                            "(L" + internal(FakeEffectType.class) + ";)Ljava/util/List;"),
                    method(
                            "cubism.editor-model.effect-parameter-groups.add-all",
                            FakeEffectGroups.class,
                            "addAll",
                            "(L" + internal(FakeEffectType.class) + ";Ljava/util/List;)V"),
                    method(
                            "cubism.editor-model.effect-parameter-groups.clear",
                            FakeEffectGroups.class,
                            "clear",
                            "(L" + internal(FakeEffectType.class) + ";)V"),
                    method(
                            "cubism.editor-model.effect-parameter-groups.update",
                            FakeEffectGroups.class,
                            "update",
                            "()V"),
                    StaticSelector.field(
                            "cubism.editor-model.effect-parameter-type.eye-blink",
                            internal(FakeEffectType.class),
                            "EYE_BLINK",
                            "L" + internal(FakeEffectType.class) + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.field(
                            "cubism.editor-model.effect-parameter-type.lipsync",
                            internal(FakeEffectType.class),
                            "LIPSYNC",
                            "L" + internal(FakeEffectType.class) + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    method(
                            "cubism.editor-model.model.parameter-set",
                            FakeModel.class,
                            "getParameterSet",
                            "()L" + internal(FakeParamSet.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParamSet.class,
                            "getParameters",
                            "()Ljava/util/List;"),
                    StaticSelector.classSelector("cubism.editor-model.parameter.class", internal(FakeParam.class)),
                    method(
                            "cubism.editor-model.parameter.source",
                            FakeParam.class,
                            "getSource",
                            "()L" + internal(FakeParamSource.class) + ";"),
                    method(
                            "cubism.editor-model.parameter.id",
                            FakeParam.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";"),
                    method(
                            "cubism.editor-model.parameter-source.guid",
                            FakeParamSource.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";"),
                    method("cubism.editor-model.id.value", FakeId.class, "getId", "()Ljava/lang/String;"),
                    method("cubism.editor-model.guid.value", FakeGuid.class, "getGuid", "()Ljava/lang/String;"),
                    StaticSelector.constructor(
                            "cubism.editor-model.simple-undo.create",
                            internal(FakeSimpleUndo.class),
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    method(
                            "cubism.editor-model.undo.add-listener",
                            FakeSimpleUndo.class,
                            "addUndoListener",
                            "(Ljava/lang/Object;)V"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class)),
                    method(
                            "cubism.editor-model.undo.add",
                            FakeCompoundEdit.class,
                            "addEdit",
                            "(Ljava/lang/Object;Z)Z"));
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    "editor-effect-parameter-groups",
                    Set.of(
                            "cubism.editor-model.effect-parameter-groups.read",
                            "cubism.editor-model.effect-parameter-groups.write"),
                    selectors,
                    FakeHost.class.getClassLoader());
        }
    }
}
