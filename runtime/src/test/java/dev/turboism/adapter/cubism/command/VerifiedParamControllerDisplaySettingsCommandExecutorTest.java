package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest;
import dev.turboism.test.Stubs;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class VerifiedParamControllerDisplaySettingsCommandExecutorTest {

    private static final String APP_INSTANCE = "cubism.ui-top-menu.app-controller.instance";

    @Test
    void updatesAllFiveFlagsAndRepaintsCanvasOnCubism52And53() {
        for (final String version : List.of("5.2.00", "5.3.05")) {
            final FakeDisplayHost host = new FakeDisplayHost();
            final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver(version));

            final EditorCommandResult result =
                    adapter.execute(new EditorParamControllerDisplaySettingsRequest(false, true, false, true, false));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status(), version);
            assertFalse(host.setting.showMarkerName, version);
            assertTrue(host.setting.showMarkerTargetLink, version);
            assertFalse(host.setting.showMoveArea, version);
            assertTrue(host.setting.showWhenPlayScene, version);
            assertFalse(host.setting.showWhenHideTrack, version);
            assertEquals(1, host.updateManager.repaintCalls, version);
        }
    }

    @Test
    void noOpFastPathSkipsMutationAndRepaintWhenAlreadyMatching() {
        final FakeDisplayHost host = new FakeDisplayHost();
        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver("5.3.05"));

        // Default fake host state is all true.
        final EditorCommandResult result =
                adapter.execute(new EditorParamControllerDisplaySettingsRequest(true, true, true, true, true));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(0, host.setting.setterCalls);
        assertEquals(0, host.updateManager.repaintCalls);
    }

    @Test
    void rollsBackAllFiveFlagsWhenRepaintFails() {
        final FakeDisplayHost host = new FakeDisplayHost();
        host.setting.showMarkerName = true;
        host.setting.showMarkerTargetLink = false;
        host.setting.showMoveArea = true;
        host.setting.showWhenPlayScene = false;
        host.setting.showWhenHideTrack = true;
        host.updateManager.failRepaint = true;

        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver("5.3.05"));
        final EditorCommandResult result =
                adapter.execute(new EditorParamControllerDisplaySettingsRequest(false, true, false, true, false));

        assertEquals(EditorCommandResult.Status.FAILED, result.status());
        assertTrue(host.setting.showMarkerName);
        assertFalse(host.setting.showMarkerTargetLink);
        assertTrue(host.setting.showMoveArea);
        assertFalse(host.setting.showWhenPlayScene);
        assertTrue(host.setting.showWhenHideTrack);
    }

    @Test
    void rejectsSilentlyIgnoredFlagWriteAndRollsBack() {
        final FakeDisplayHost host = new FakeDisplayHost();
        host.setting.ignoreShowWhenHideTrackWrite = true;

        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver("5.3.05"));
        final EditorCommandResult result =
                adapter.execute(new EditorParamControllerDisplaySettingsRequest(false, false, false, false, false));

        assertEquals(EditorCommandResult.Status.FAILED, result.status());
        assertTrue(host.setting.showMarkerName);
        assertTrue(host.setting.showMarkerTargetLink);
        assertTrue(host.setting.showMoveArea);
        assertTrue(host.setting.showWhenPlayScene);
        assertTrue(host.setting.showWhenHideTrack);
    }

    @Test
    void failsClosedAsUnsupportedOnCubism51() {
        final FakeDisplayHost host = new FakeDisplayHost();
        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver("5.1.03"));

        final EditorCommandResult result =
                adapter.execute(new EditorParamControllerDisplaySettingsRequest(false, false, false, false, false));

        assertEquals(EditorCommandResult.Status.UNSUPPORTED_VERSION, result.status());
        assertEquals(0, host.setting.setterCalls);
        assertEquals(0, host.updateManager.repaintCalls);
    }

    @Test
    void serviceAllowsDisplaySettingsWithReadPermissionOnlyAndDeniesWithoutIt() {
        final FakeDisplayHost host = new FakeDisplayHost();
        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(host.resolver("5.3.05"));

        final RuntimeEditorCommandService deniedService = new RuntimeEditorCommandService(
                adapter, new CubismPermissionGate("plugin-denied", List.of(), ignored -> {}, Clock.systemUTC()));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                deniedService
                        .execute(new EditorParamControllerDisplaySettingsRequest(false, true, false, true, false))
                        .status());
        assertEquals(0, host.setting.setterCalls);

        final RuntimeEditorCommandService readService = new RuntimeEditorCommandService(
                adapter,
                new CubismPermissionGate(
                        "plugin-read",
                        List.of(Stubs.permission(RuntimeEditorCommandService.READ_PERMISSION, "plugin", "test")),
                        ignored -> {},
                        Clock.systemUTC()));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                readService
                        .execute(new EditorParamControllerDisplaySettingsRequest(false, true, false, true, false))
                        .status());
        assertFalse(host.setting.showMarkerName);
        assertEquals(1, host.updateManager.repaintCalls);
    }

    private static final class FakeDisplayHost {
        final FakeParamCtrlSetting setting = new FakeParamCtrlSetting();
        final FakeToolSetting toolSetting = new FakeToolSetting(setting);
        final FakeAppSetting appSetting = new FakeAppSetting(toolSetting);
        final FakeUpdateManager updateManager = new FakeUpdateManager();
        final FakeCanvasPack canvasPack = new FakeCanvasPack(updateManager);
        final FakeAppController appController = new FakeAppController(canvasPack);

        VerifiedMemberResolver resolver(final String version) {
            FakeAppSetting.INSTANCE = appSetting;
            FakeAppController.INSTANCE = appController;
            final List<StaticSelector> selectors = new ArrayList<>();
            selectors.add(StaticSelector.staticMethod(
                    APP_INSTANCE,
                    internal(FakeAppController.class),
                    "instance",
                    "()L" + internal(FakeAppController.class) + ";",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    Aliases.CANVAS_COMPLETE_PACK,
                    internal(FakeAppController.class),
                    "currentPack",
                    "()L" + internal(FakeCanvasPack.class) + ";",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    Aliases.GRID_UPDATE_MANAGER,
                    internal(FakeCanvasPack.class),
                    "updateManager",
                    "()L" + internal(FakeUpdateManager.class) + ";",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.staticMethod(
                    Aliases.GRID_REPAINT_DEFAULT,
                    internal(FakeUpdateManager.class),
                    "repaintDefault",
                    "(L" + internal(FakeUpdateManager.class) + ";Ljava/lang/Object;ILjava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            if (version.compareTo("5.2.00") >= 0) {
                selectors.add(StaticSelector.field(
                        Aliases.PARAM_CTRL_DISPLAY_APP_SETTING_INSTANCE,
                        internal(FakeAppSetting.class),
                        "INSTANCE",
                        "L" + internal(FakeAppSetting.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_GET_TOOL,
                        internal(FakeAppSetting.class),
                        "getTool",
                        "()L" + internal(FakeToolSetting.class) + ";",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_GET_SETTING,
                        internal(FakeToolSetting.class),
                        "getParamCtrlSetting",
                        "()L" + internal(FakeParamCtrlSetting.class) + ";",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_MARKER_NAME,
                        internal(FakeParamCtrlSetting.class),
                        "getShowMarkerName",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_MARKER_NAME,
                        internal(FakeParamCtrlSetting.class),
                        "setShowMarkerName",
                        "(Z)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_MARKER_TARGET_LINK,
                        internal(FakeParamCtrlSetting.class),
                        "getShowMarkerTargetLink",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_MARKER_TARGET_LINK,
                        internal(FakeParamCtrlSetting.class),
                        "setShowMarkerTargetLink",
                        "(Z)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_MOVE_AREA,
                        internal(FakeParamCtrlSetting.class),
                        "getShowMoveArea",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_MOVE_AREA,
                        internal(FakeParamCtrlSetting.class),
                        "setShowMoveArea",
                        "(Z)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_WHEN_PLAY_SCENE,
                        internal(FakeParamCtrlSetting.class),
                        "getShowWhenPlayScene",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_WHEN_PLAY_SCENE,
                        internal(FakeParamCtrlSetting.class),
                        "setShowWhenPlayScene",
                        "(Z)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_WHEN_HIDE_TRACK,
                        internal(FakeParamCtrlSetting.class),
                        "getShowWhenHideTrack",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.method(
                        Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_WHEN_HIDE_TRACK,
                        internal(FakeParamCtrlSetting.class),
                        "setShowWhenHideTrack",
                        "(Z)V",
                        StaticSelector.ACCESS_PUBLIC));
            }
            final List<String> aliases =
                    selectors.stream().map(StaticSelector::alias).toList();
            return TestVerifiedResolvers.create(
                    version,
                    "cubism.top-menu",
                    Set.of("cubism.top-menu.dispatch"),
                    Map.of("cubism.top-menu.dispatch", aliases),
                    selectors,
                    VerifiedParamControllerDisplaySettingsCommandExecutorTest.class.getClassLoader());
        }

        private static String internal(final Class<?> type) {
            return type.getName().replace('.', '/');
        }
    }

    public static final class FakeAppController {
        public static FakeAppController INSTANCE;
        private final FakeCanvasPack canvasPack;

        FakeAppController(final FakeCanvasPack canvasPack) {
            this.canvasPack = canvasPack;
        }

        public static FakeAppController instance() {
            return INSTANCE;
        }

        public FakeCanvasPack currentPack() {
            return canvasPack;
        }
    }

    public static final class FakeAppSetting {
        public static FakeAppSetting INSTANCE;
        private final FakeToolSetting tool;

        FakeAppSetting(final FakeToolSetting tool) {
            this.tool = tool;
        }

        public FakeToolSetting getTool() {
            return tool;
        }
    }

    public static final class FakeToolSetting {
        private final FakeParamCtrlSetting setting;

        FakeToolSetting(final FakeParamCtrlSetting setting) {
            this.setting = setting;
        }

        public FakeParamCtrlSetting getParamCtrlSetting() {
            return setting;
        }
    }

    public static final class FakeParamCtrlSetting {
        boolean showMarkerName = true;
        boolean showMarkerTargetLink = true;
        boolean showMoveArea = true;
        boolean showWhenPlayScene = true;
        boolean showWhenHideTrack = true;
        boolean ignoreShowWhenHideTrackWrite;
        int setterCalls;

        public boolean getShowMarkerName() {
            return showMarkerName;
        }

        public void setShowMarkerName(final boolean value) {
            setterCalls++;
            showMarkerName = value;
        }

        public boolean getShowMarkerTargetLink() {
            return showMarkerTargetLink;
        }

        public void setShowMarkerTargetLink(final boolean value) {
            setterCalls++;
            showMarkerTargetLink = value;
        }

        public boolean getShowMoveArea() {
            return showMoveArea;
        }

        public void setShowMoveArea(final boolean value) {
            setterCalls++;
            showMoveArea = value;
        }

        public boolean getShowWhenPlayScene() {
            return showWhenPlayScene;
        }

        public void setShowWhenPlayScene(final boolean value) {
            setterCalls++;
            showWhenPlayScene = value;
        }

        public boolean getShowWhenHideTrack() {
            return showWhenHideTrack;
        }

        public void setShowWhenHideTrack(final boolean value) {
            setterCalls++;
            if (!ignoreShowWhenHideTrackWrite) {
                showWhenHideTrack = value;
            }
        }
    }

    public static final class FakeCanvasPack {
        private final FakeUpdateManager updateManager;

        FakeCanvasPack(final FakeUpdateManager updateManager) {
            this.updateManager = updateManager;
        }

        public FakeUpdateManager updateManager() {
            return updateManager;
        }
    }

    public static final class FakeUpdateManager {
        int repaintCalls;
        boolean failRepaint;

        public static void repaintDefault(
                final FakeUpdateManager manager, final Object a, final int flags, final Object b) {
            manager.repaintCalls++;
            if (manager.failRepaint) {
                throw new IllegalStateException("repaint failed");
            }
        }
    }
}
