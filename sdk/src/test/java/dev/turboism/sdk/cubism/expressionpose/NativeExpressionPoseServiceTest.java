package dev.turboism.sdk.cubism.expressionpose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.BlendMode;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionParameterSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionParameterUpdate;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseGroupSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PosePartRowSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseRowUpdate;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ViewerWindowState;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.ui.UserFileHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

final class NativeExpressionPoseServiceTest {

    @Test
    void blendModeRoundTripsExp3Names() {
        assertEquals(BlendMode.ADD, BlendMode.fromExp3Name("Add"));
        assertEquals(BlendMode.MULTIPLY, BlendMode.fromExp3Name("Multiply"));
        assertEquals(BlendMode.OVERWRITE, BlendMode.fromExp3Name("Overwrite"));
        assertEquals(BlendMode.ADD, BlendMode.fromExp3Name("TYPE_ADD"));
        assertEquals(BlendMode.MULTIPLY, BlendMode.fromExp3Name("TYPE_MULT"));
        assertEquals(BlendMode.OVERWRITE, BlendMode.fromExp3Name("TYPE_OVERWRITE"));
        assertEquals("Add", BlendMode.ADD.exp3Name());
        assertEquals("Multiply", BlendMode.MULTIPLY.exp3Name());
        assertEquals("Overwrite", BlendMode.OVERWRITE.exp3Name());
        assertThrows(IllegalArgumentException.class, () -> BlendMode.fromExp3Name("Unknown"));
    }

    @Test
    void unavailableSentinelFailsClosed() {
        final NativeExpressionPoseService service = NativeExpressionPoseService.unavailable();
        final ViewerWindowState state = service.windowState();
        assertFalse(state.available());
        assertFalse(state.open());
        assertFalse(state.projectLoaded());
        assertEquals("", state.projectPath());
        assertEquals(0, state.expressionCount());
        assertFalse(state.poseLoaded());

        assertThrows(UnsupportedOperationException.class, service::openWindow);
        assertThrows(UnsupportedOperationException.class, service::closeWindow);
        assertThrows(UnsupportedOperationException.class, () -> service.openProject(Path.of("/tmp/model.model3.json")));
        assertThrows(UnsupportedOperationException.class, () -> service.openProject(dummyHandle()));
        assertThrows(UnsupportedOperationException.class, service::saveProject);
        assertThrows(
                UnsupportedOperationException.class, () -> service.saveProjectAs(Path.of("/tmp/model.model3.json")));
        assertThrows(UnsupportedOperationException.class, () -> service.saveProjectAs(dummyHandle()));
        assertThrows(UnsupportedOperationException.class, () -> service.createExpression("Smile", "Smile.exp3.json"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.importExpression("Smile", Path.of("/tmp/Smile.exp3.json")));
        assertThrows(UnsupportedOperationException.class, () -> service.importExpression("Smile", dummyHandle()));
        assertThrows(UnsupportedOperationException.class, () -> service.deleteExpression("Smile"));
        assertThrows(UnsupportedOperationException.class, () -> service.createPose("model.pose3.json"));
        assertThrows(UnsupportedOperationException.class, () -> service.importPose(Path.of("/tmp/model.pose3.json")));
        assertThrows(UnsupportedOperationException.class, () -> service.importPose(dummyHandle()));
        assertThrows(UnsupportedOperationException.class, service::deletePose);

        assertThrows(UnsupportedOperationException.class, service::listExpressions);
        assertThrows(UnsupportedOperationException.class, () -> service.expression("Smile"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.updateExpression(
                        new ExpressionUpdateRequest("Smile", null, false, null, false, List.of())));
        assertThrows(UnsupportedOperationException.class, () -> service.saveExpression("Smile"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.saveExpressionTo("Smile", Path.of("/tmp/smile.exp3.json")));
        assertThrows(UnsupportedOperationException.class, () -> service.saveExpressionTo("Smile", dummyHandle()));
        assertThrows(UnsupportedOperationException.class, service::pose);
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.updatePose(new PoseUpdateRequest(true, 500, List.of())));
        assertThrows(UnsupportedOperationException.class, service::savePose);
        assertThrows(UnsupportedOperationException.class, () -> service.savePoseTo(Path.of("/tmp/model.pose3.json")));
        assertThrows(UnsupportedOperationException.class, () -> service.savePoseTo(dummyHandle()));
        assertThrows(UnsupportedOperationException.class, () -> service.previewExpression("Smile"));
        assertThrows(UnsupportedOperationException.class, service::syncPosePreview);
    }

    @Test
    void defaultUserFileHandleSaveMethodsFailClosed() {
        final NativeExpressionPoseService defaultOnly = (NativeExpressionPoseService) Proxy.newProxyInstance(
                NativeExpressionPoseService.class.getClassLoader(),
                new Class<?>[] {NativeExpressionPoseService.class},
                (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new AssertionError("Unexpected non-default call: " + method.getName());
                });
        assertThrows(UnsupportedOperationException.class, () -> defaultOnly.saveExpressionTo("Smile", dummyHandle()));
        assertThrows(UnsupportedOperationException.class, () -> defaultOnly.savePoseTo(dummyHandle()));
    }

    @Test
    void recordsValidateArguments() {
        assertThrows(
                IllegalArgumentException.class, () -> new ExpressionParameterSnapshot("", true, BlendMode.ADD, 1.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ExpressionParameterSnapshot("ParamEyeLOpen", true, BlendMode.ADD, Float.NaN));
        assertThrows(
                IllegalArgumentException.class, () -> new ExpressionSnapshot("Smile", "", -1, 500, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new PosePartRowSnapshot("PartArmA", -1, ""));
        assertThrows(IllegalArgumentException.class, () -> new PoseGroupSnapshot(-1, List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PoseSnapshot(true, true, "", -10, false, List.of(), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ExpressionParameterUpdate("ParamEyeLOpen", true, BlendMode.ADD, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new PoseRowUpdate("PartArmA", -1, ""));
    }

    @Test
    void exportExpressionSnapshotExportsOnlyEnabledParametersAndNeverFallsBackToAllParams() {
        final CubismModel model = strictDefaultOnlyModel();

        final ExpressionSnapshot snapshot = new ExpressionSnapshot(
                "Smile",
                "/tmp/Smile.exp3.json",
                500,
                250,
                false,
                List.of(
                        new ExpressionParameterSnapshot("ParamMouthForm", true, BlendMode.ADD, 1.0f),
                        new ExpressionParameterSnapshot("ParamEyeLOpen", false, BlendMode.MULTIPLY, 0.2f),
                        new ExpressionParameterSnapshot("ParamCheek", true, BlendMode.OVERWRITE, 0.75f)));

        final String json = model.exportExpressionJson(snapshot);
        assertTrue(json.contains("\"FadeInTime\":0.5"), json);
        assertTrue(json.contains("\"FadeOutTime\":0.25"), json);
        assertTrue(json.contains("\"Id\":\"ParamMouthForm\""), json);
        assertTrue(json.contains("\"Blend\":\"Add\""), json);
        assertTrue(json.contains("\"Id\":\"ParamCheek\""), json);
        assertTrue(json.contains("\"Blend\":\"Overwrite\""), json);
        assertFalse(json.contains("ParamEyeLOpen"), json);

        final ExpressionSnapshot emptyEnabled = new ExpressionSnapshot(
                "Neutral",
                "",
                500,
                500,
                false,
                List.of(new ExpressionParameterSnapshot("ParamMouthForm", false, BlendMode.ADD, 0.0f)));
        final String emptyJson = model.exportExpressionJson(emptyEnabled);
        assertTrue(emptyJson.contains("\"Parameters\":[]"), emptyJson);
    }

    @Test
    void exportPoseSnapshotExportsExplicitGroupsAndNeverFallsBackToHeuristics() {
        final CubismModel model = strictDefaultOnlyModel();

        final PoseSnapshot snapshot = new PoseSnapshot(
                true,
                true,
                "/tmp/model.pose3.json",
                300,
                false,
                List.of(
                        new PosePartRowSnapshot("PartArmA", 0, "PartSleeveA"),
                        new PosePartRowSnapshot("PartArmB", 0, "")),
                List.of(new PoseGroupSnapshot(
                        0,
                        List.of(
                                new PosePartRowSnapshot("PartArmA", 0, "PartSleeveA"),
                                new PosePartRowSnapshot("PartArmB", 0, "")))));

        final String json = model.exportPoseJson(snapshot);
        assertTrue(json.contains("\"FadeInTime\":0.3"), json);
        assertTrue(json.contains("\"Id\":\"PartArmA\""), json);
        assertTrue(json.contains("\"PartSleeveA\""), json);
        assertTrue(json.contains("\"Id\":\"PartArmB\""), json);

        final PoseSnapshot emptyPose = new PoseSnapshot(true, true, "", 500, false, List.of(), List.of());
        final String emptyJson = model.exportPoseJson(emptyPose);
        assertTrue(emptyJson.contains("\"Groups\":[]"), emptyJson);
    }

    private static CubismModel strictDefaultOnlyModel() {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new AssertionError("Snapshot export must not fall back to CubismModel." + method.getName());
                });
    }

    private static UserFileHandle dummyHandle() {
        return (UserFileHandle) Proxy.newProxyInstance(
                UserFileHandle.class.getClassLoader(),
                new Class<?>[] {UserFileHandle.class},
                (proxy, method, args) -> null);
    }
}
