package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class VerifiedParameterSettingsCommandExecutorPasteBlendTest {

    private static final String APP_INSTANCE_ALIAS = "app.instance";
    private static final int PUBLIC = Modifier.PUBLIC;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;

    @Test
    void pasteBlendSettingV52WritesBothManagerAndStateAndVerifiesReadback() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.executorV52("5.3.05");

        final EditorCommandResult result = executor.execute(new EditorPasteBlendSettingRequest(false, 0.35f), null);

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(0.35f, host.v52Data.weight, 1e-4f);
        assertFalse(host.v52Data.overwrite);
        assertEquals(0.35f, host.v52State.weight, 1e-4f);
        assertFalse(host.v52State.flag);
    }

    @Test
    void pasteBlendSettingV52RollsBackAllFieldsOnReadbackMismatch() {
        final FakeHost host = new FakeHost();
        host.v52Data.weight = 0.8f;
        host.v52Data.overwrite = true;
        host.v52State.weight = 0.8f;
        host.v52State.flag = true;
        host.v52State.corruptReadback = true;

        final VerifiedParameterSettingsCommandExecutor executor = host.executorV52("5.2.00");

        assertThrows(
                IllegalStateException.class,
                () -> executor.execute(new EditorPasteBlendSettingRequest(false, 0.25f), null));

        assertEquals(0.8f, host.v52Data.weight, 1e-4f);
        assertTrue(host.v52Data.overwrite);
        assertEquals(0.8f, host.v52State.weight, 1e-4f);
        assertTrue(host.v52State.flag);
    }

    @Test
    void pasteBlendSettingV50WritesSavesAndReloadsForReadback() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = host.executorV50("5.1.03");

        final EditorCommandResult result = executor.execute(new EditorPasteBlendSettingRequest(false, 0.65f), null);

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(65.0f, host.persistedWeight100, 0.01f);
        assertFalse(host.persistedShowPreview);
        assertEquals(1, host.saveCount);
    }

    @Test
    void pasteBlendSettingV50RollsBackPersistedConfigOnSaveFailure() {
        final FakeHost host = new FakeHost();
        host.persistedWeight100 = 80.0f;
        host.persistedShowPreview = true;
        host.failNextSave = true;

        final VerifiedParameterSettingsCommandExecutor executor = host.executorV50("5.0.00");

        assertThrows(
                RuntimeException.class, () -> executor.execute(new EditorPasteBlendSettingRequest(false, 0.15f), null));

        assertEquals(80.0f, host.persistedWeight100, 0.01f);
        assertTrue(host.persistedShowPreview);
    }

    @Test
    void pasteBlendSettingRejectsWhenCanvasIsEditingWithoutMutatingState() {
        final FakeHost host = new FakeHost();
        host.editing = true;
        host.v52Data.weight = 0.9f;
        host.v52Data.overwrite = true;

        final VerifiedParameterSettingsCommandExecutor executor = host.executorV52("5.3.05");
        final EditorCommandResult result = executor.execute(new EditorPasteBlendSettingRequest(false, 0.1f), null);

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertEquals(0.9f, host.v52Data.weight, 1e-4f);
        assertTrue(host.v52Data.overwrite);
    }

    @Test
    void pasteBlendSettingReturnsUnavailableWhenExtendedResolverIsAbsent() {
        final FakeHost host = new FakeHost();
        final VerifiedParameterSettingsCommandExecutor executor = new VerifiedParameterSettingsCommandExecutor(
                new VerifiedCommandSupport(host.baseResolver("5.3.05"), APP_INSTANCE_ALIAS), null, null);

        final EditorCommandResult result = executor.execute(new EditorPasteBlendSettingRequest(true, 0.5f), null);

        assertEquals(EditorCommandResult.Status.UNAVAILABLE, result.status());
    }

    static final class FakeHost {
        static FakeHost current;

        boolean editing;
        float persistedWeight100 = 100.0f;
        boolean persistedShowPreview = true;
        boolean failNextSave;
        int saveCount;

        final FakeV52Data v52Data = new FakeV52Data();
        final FakeV52Manager v52Manager = new FakeV52Manager(v52Data);
        final FakeV52State v52State = new FakeV52State();

        FakeHost() {
            current = this;
            FakeApp.instance = new FakeApp();
            FakeV52Manager.instance = v52Manager;
            FakeV52StateHolder.state = v52State;
            FakeV50Manager.instance = new FakeV50Manager();
        }

        VerifiedParameterSettingsCommandExecutor executorV52(final String cubismVersion) {
            return new VerifiedParameterSettingsCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(cubismVersion), APP_INSTANCE_ALIAS),
                    extendedResolverV52(cubismVersion),
                    null);
        }

        VerifiedParameterSettingsCommandExecutor executorV50(final String cubismVersion) {
            return new VerifiedParameterSettingsCommandExecutor(
                    new VerifiedCommandSupport(baseResolver(cubismVersion), APP_INSTANCE_ALIAS),
                    extendedResolverV50(cubismVersion),
                    null);
        }

        VerifiedMemberResolver baseResolver(final String cubismVersion) {
            final String app = internal(FakeApp.class);
            final String view = internal(FakeViewContext.class);
            final String doc = internal(FakeDocument.class);
            final String edit = internal(FakeEditMode.class);
            final String source = internal(FakeModelSource.class);
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(APP_INSTANCE_ALIAS, app, "instance", "()L" + app + ";", PUBLIC_STATIC),
                    StaticSelector.method(
                            Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app, "currentViewContext", "()L" + view + ";", PUBLIC),
                    StaticSelector.classSelector(Aliases.CANVAS_MODELING_VIEW, view),
                    StaticSelector.method(Aliases.CANVAS_MODELING_DOC, view, "modelingDoc", "()L" + doc + ";", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_EDIT_MODE, doc, "editMode", "()L" + edit + ";", PUBLIC),
                    StaticSelector.classSelector(Aliases.CANVAS_EDIT_MODE_MAIN, edit),
                    StaticSelector.method(
                            Aliases.CANVAS_MODEL_SOURCE, doc, "modelSource", "()L" + source + ";", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_CANVAS, source, "canvas", "()Ljava/lang/Object;", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_MODEL, view, "model", "()Ljava/lang/Object;", PUBLIC),
                    StaticSelector.method(
                            Aliases.CANVAS_UNDO_MANAGER, edit, "undoManager", "()Ljava/lang/Object;", PUBLIC),
                    StaticSelector.method(Aliases.CANVAS_IS_EDITING, edit, "isEditing", "()Z", PUBLIC));
            return TestVerifiedResolvers.create(
                    cubismVersion,
                    "adapter.ui.top-menu",
                    Set.of("cubism.ui-top-menu"),
                    selectors,
                    FakeHost.class.getClassLoader());
        }

        private VerifiedMemberResolver extendedResolverV52(final String cubismVersion) {
            final String mgr = internal(FakeV52Manager.class);
            final String data = internal(FakeV52Data.class);
            final String holder = internal(FakeV52StateHolder.class);
            final String state = internal(FakeV52State.class);
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.field(
                            Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_INSTANCE,
                            mgr,
                            "instance",
                            "L" + mgr + ";",
                            PUBLIC_STATIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_GET_DATA,
                            mgr,
                            "getData",
                            "()L" + data + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_WEIGHT, data, "getWeight", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_WEIGHT, data, "setWeight", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_OVERWRITE, data, "getOverwrite", "()Z", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_OVERWRITE, data, "setOverwrite", "(Z)V", PUBLIC),
                    StaticSelector.field(
                            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_FIELD,
                            holder,
                            "state",
                            "L" + state + ";",
                            PUBLIC_STATIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_WEIGHT, state, "getWeight", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_WEIGHT, state, "setWeight", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_FLAG, state, "getFlag", "()Z", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_FLAG, state, "setFlag", "(Z)V", PUBLIC));
            return TestVerifiedResolvers.create(
                    cubismVersion,
                    EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandExtendedVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeHost.class.getClassLoader());
        }

        private VerifiedMemberResolver extendedResolverV50(final String cubismVersion) {
            final String setting = internal(FakeV50Setting.class);
            final String blend = internal(FakeV50BlendSetting.class);
            final String option = internal(FakeV50OptionSetting.class);
            final String mgr = internal(FakeV50Manager.class);
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.classSelector(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CLASS, setting),
                    StaticSelector.constructor(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CTOR, setting, "()V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_LOAD, setting, "load", "()V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_SAVE, setting, "save", "()V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_GET_BLEND_SETTING,
                            setting,
                            "getBlendSetting",
                            "()L" + blend + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_GET_OPTION_SETTING,
                            setting,
                            "getOptionSetting",
                            "()L" + option + ";",
                            PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_GET_WEIGHT100, blend, "getWeight100", "()F", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_SET_WEIGHT100, blend, "setWeight100", "(F)V", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_GET_SHOW_PREVIEW, option, "getShowPreview", "()Z", PUBLIC),
                    StaticSelector.method(
                            Aliases.EXTENDED_PASTE_BLEND_V50_SET_SHOW_PREVIEW,
                            option,
                            "setShowPreview",
                            "(Z)V",
                            PUBLIC),
                    StaticSelector.field(
                            Aliases.EXTENDED_PASTE_BLEND_V50_PASTE_SETTING_MANAGER,
                            mgr,
                            "instance",
                            "L" + mgr + ";",
                            PUBLIC_STATIC));
            return TestVerifiedResolvers.create(
                    cubismVersion,
                    EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandExtendedVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeHost.class.getClassLoader());
        }

        private static String internal(final Class<?> type) {
            return type.getName().replace('.', '/');
        }
    }

    public static final class FakeApp {
        public static FakeApp instance;

        public static FakeApp instance() {
            return instance;
        }

        public FakeViewContext currentViewContext() {
            return new FakeViewContext();
        }
    }

    public static final class FakeViewContext {
        public FakeDocument modelingDoc() {
            return new FakeDocument();
        }

        public Object model() {
            return new Object();
        }
    }

    public static final class FakeDocument {
        public FakeModelSource modelSource() {
            return new FakeModelSource();
        }

        public FakeEditMode editMode() {
            return new FakeEditMode();
        }
    }

    public static final class FakeModelSource {
        public Object canvas() {
            return new Object();
        }
    }

    public static final class FakeEditMode {
        public boolean isEditing() {
            return FakeHost.current.editing;
        }

        public Object undoManager() {
            return new Object();
        }
    }

    public static final class FakeV52Manager {
        public static FakeV52Manager instance;
        private final FakeV52Data data;

        FakeV52Manager(final FakeV52Data data) {
            this.data = data;
        }

        public FakeV52Data getData() {
            return data;
        }
    }

    public static final class FakeV52Data {
        float weight = 1.0f;
        boolean overwrite = true;

        public float getWeight() {
            return weight;
        }

        public void setWeight(final float weight) {
            this.weight = weight;
        }

        public boolean getOverwrite() {
            return overwrite;
        }

        public void setOverwrite(final boolean overwrite) {
            this.overwrite = overwrite;
        }
    }

    public static final class FakeV52StateHolder {
        public static FakeV52State state;
    }

    public static final class FakeV52State {
        float weight = 1.0f;
        boolean flag = true;
        boolean corruptReadback;
        boolean written;

        public float getWeight() {
            return corruptReadback && written ? -1.0f : weight;
        }

        public void setWeight(final float weight) {
            this.written = true;
            this.weight = weight;
        }

        public boolean getFlag() {
            return flag;
        }

        public void setFlag(final boolean flag) {
            this.flag = flag;
        }
    }

    public static final class FakeV50Manager {
        public static FakeV50Manager instance;
    }

    public static final class FakeV50Setting {
        private final FakeV50BlendSetting blend = new FakeV50BlendSetting();
        private final FakeV50OptionSetting option = new FakeV50OptionSetting();

        public FakeV50Setting() {}

        public void load() {
            blend.weight100 = FakeHost.current.persistedWeight100;
            option.showPreview = FakeHost.current.persistedShowPreview;
        }

        public void save() {
            if (FakeHost.current.failNextSave) {
                FakeHost.current.failNextSave = false;
                throw new IllegalStateException("simulated save failure");
            }
            FakeHost.current.persistedWeight100 = blend.weight100;
            FakeHost.current.persistedShowPreview = option.showPreview;
            FakeHost.current.saveCount++;
        }

        public FakeV50BlendSetting getBlendSetting() {
            return blend;
        }

        public FakeV50OptionSetting getOptionSetting() {
            return option;
        }
    }

    public static final class FakeV50BlendSetting {
        float weight100 = 100.0f;

        public float getWeight100() {
            return weight100;
        }

        public void setWeight100(final float weight100) {
            this.weight100 = weight100;
        }
    }

    public static final class FakeV50OptionSetting {
        boolean showPreview = true;

        public boolean getShowPreview() {
            return showPreview;
        }

        public void setShowPreview(final boolean showPreview) {
            this.showPreview = showPreview;
        }
    }
}
