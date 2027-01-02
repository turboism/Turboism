package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorEditExtensionInterpolationRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies the unified {@code CEViewContext_FormAnimationView} modeling guard across
 * {@link VerifiedCommandSupport}, all 25 modeling context entry points in all 7 modeling command
 * executors, and static source guardrails preventing future executors from bypassing
 * {@link VerifiedCommandSupport#openModelingContext()}.
 */
final class FormAnimationViewModelingGuardTest {

    private static final Path COMMAND_SOURCE_DIR = Path.of("src/main/java/dev/turboism/adapter/cubism/command");

    private static final Set<String> EXPECTED_MODELING_EXECUTORS = Set.of(
            "VerifiedModelingCommandExecutor.java",
            "VerifiedModelingKeyformCommandExecutor.java",
            "VerifiedModelingMeshCommandExecutor.java",
            "VerifiedParameterSettingsCommandExecutor.java",
            "VerifiedValidationAndToolsCommandExecutor.java",
            "VerifiedWave2ModelingCommandExecutor.java",
            "VerifiedModelingMultiKeyCommandExecutor.java");

    /**
     * Explicit allowlist of non-modeling-edit command executors permitted to check
     * {@code CANVAS_MODELING_VIEW} directly (read-only export/snapshot, grid repaint, part package).
     * None of the 7 modeling command executors may appear here.
     */
    private static final Set<String> ALLOWED_DIRECT_MODELING_VIEW_EXECUTORS = Set.of(
            "VerifiedExportCommandExecutor.java",
            "VerifiedGridSettingsCommandExecutor.java",
            "VerifiedPartPackageCommandExecutor.java",
            "VerifiedSnapshotCommandExecutor.java");

    /**
     * Explicit allowlist of command executors permitted to opt in to
     * {@code openModelingContextAllowingFormAnimationView()}.
     */
    private static final Set<String> ALLOWED_FORM_ANIMATION_OPT_IN_EXECUTORS = Set.of();

    private static final List<String> RETIRED_FORM_ANIMATION_ALIASES = List.of(
            "cubism.editor-command.modeling.view-context.form-animation.class",
            "cubism.editor-command.extended.view-context.form-animation-view");

    @Test
    void openModelingContextFailsClosedOnFormAnimationViewAndExplicitOptInAllowsIt() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        final VerifiedCommandSupport support = host.commandSupport();

        assertNotNull(support.openModelingContext(), "standard modeling view must open normally");

        host.formAnimationViewActive = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.InvalidState.class,
                support::openModelingContext,
                "default openModelingContext() must fail closed on CEViewContext_FormAnimationView");

        final VerifiedCommandSupport.ModelingContext optIn = support.openModelingContextAllowingFormAnimationView();
        assertNotNull(optIn, "explicit opt-in must succeed on CEViewContext_FormAnimationView");
        assertTrue(
                optIn.viewContext() instanceof VerifiedExtendedEditorCommandsTest.FakeFormAnimationViewContext,
                "opt-in context must expose the active FormAnimationView instance");
    }

    @Test
    void verifiedModelingCommandExecutorRejectsFormAnimationViewAcrossAllThreeEntryPoints() {
        // 1. MODEL_SETTING (canvasSetting)
        // 2. RESIZE_MODEL_DOCUMENT (resizeModelDocument)
        // 3. MODELING_REFLECTION (modelingReflection)
        final List<EditorParameterizedRequest> requests = List.of(
                new EditorCanvasSettingsRequest(1200, 1000),
                new EditorResizeModelRequest(150),
                new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL));

        for (final EditorParameterizedRequest request : requests) {
            final VerifiedWave1CommandExecutorsTest.Wave1FakeHost host =
                    new VerifiedWave1CommandExecutorsTest.Wave1FakeHost();
            final VerifiedTypedEditorCommandAdapterTest.FakeHost base = host.base;
            final VerifiedMemberResolver topMenu = base.resolver("5.3.05");
            final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                    topMenu, topMenu, topMenu, null, host.modelingResolver("5.3.05"), null, null, null, null);

            // Switch to CEViewContext_FormAnimationView (subclass of CEViewContext_Modeling).
            base.viewKind = "form-animation";

            final EditorCommandResult rejected = adapter.execute(request);
            assertEquals(
                    EditorCommandResult.Status.INVALID_STATE,
                    rejected.status(),
                    "FormAnimationView must be rejected for " + request.commandId());
            assertEquals(
                    0,
                    base.group.undoCount,
                    "FormAnimationView rejection must not admit undo items for " + request.commandId());
            assertFalse(
                    base.document.dirty,
                    "FormAnimationView rejection must not mark document dirty for " + request.commandId());
            assertEquals(
                    0,
                    host.reflectionApplyCalls,
                    "FormAnimationView rejection must not invoke reflection for " + request.commandId());
            assertEquals(
                    0,
                    host.legacyReflectCalls,
                    "FormAnimationView rejection must not invoke legacy dialog reflect for " + request.commandId());

            // Restoring standard ModelingView executes the exact same request cleanly, proving the
            // failure above came from the FormAnimationView guard rather than an earlier precondition.
            base.viewKind = "modeling";
            final EditorCommandResult executed = adapter.execute(request);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    executed.status(),
                    "Standard ModelingView must execute cleanly for " + request.commandId());
        }
    }

    @Test
    void modelingKeyformMeshAndMultiKeyExecutorsRejectFormAnimationViewAcrossAllThirteenEntryPoints() {
        // Covers all 7 VerifiedModelingKeyformCommandExecutor paths (6 methods + model-wide autoBlend4Corner),
        // all 4 VerifiedModelingMeshCommandExecutor paths, and both VerifiedModelingMultiKeyCommandExecutor paths.
        final Map<String, EditorParameterizedRequest> requests = new LinkedHashMap<>();
        requests.put("autoBlend4Corner(selected)", new EditorAutoBlend4CornerRequest(true, true, true, true));
        requests.put(
                "autoBlend4Corner(modelWide)",
                new EditorAutoBlend4CornerRequest(
                        true,
                        true,
                        true,
                        false,
                        "ParamAngleX",
                        "ParamAngleY",
                        true,
                        true,
                        true,
                        true,
                        EditorAutoBlend4CornerRequest.TargetType.ALL_OBJECT,
                        EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                        false,
                        false));
        requests.put(
                "editExtensionInterpolation",
                new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX", EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL, 8, 1.0f));
        requests.put("inversionOfMovement", new EditorInversionOfMovementRequest("ParamAngleX", true, false));
        requests.put("editReverseAllKeys", new EditorEditReverseAllKeysRequest("ParamAngleX"));
        requests.put("autoCreateDeformers", new EditorAutoCreateDeformersRequest("ParentDeformer", true));
        requests.put(
                "addParameterForRotationDeformer",
                new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 30.0f, 2));
        requests.put("resizeArtMeshWithScale", new EditorResizeArtMeshWithScaleRequest(2.0, 2.0));
        requests.put("generateMesh", new EditorGenerateMeshInModelingModeRequest(20, 15, 5));
        requests.put("changeAllMeshDrawOrder", EditorChangeAllMeshDrawOrderRequest.autoStep());
        requests.put("changeSelectedMeshDrawOrder", EditorChangeMeshDrawOrderRequest.of(15, 10));
        requests.put("editMultiKey", new EditorEditMultiKeyRequest(Optional.of(0.75f), Optional.of(420)));
        requests.put(
                "editMultiKeyForArtPath",
                new EditorEditMultiKeyForArtPathRequest(
                        List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(30.0f))),
                        List.of()));

        for (final Map.Entry<String, EditorParameterizedRequest> entry : requests.entrySet()) {
            final String label = entry.getKey();
            final EditorParameterizedRequest request = entry.getValue();
            final VerifiedWave1Wave2ExecutorsTest.FakeModelingHost host =
                    new VerifiedWave1Wave2ExecutorsTest.FakeModelingHost();
            final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

            // Switch to CEViewContext_FormAnimationView.
            host.app.vc = new VerifiedWave1Wave2ExecutorsTest.FakeFormAnimationViewContext(host.document, host.model);
            final int beginBefore = host.editMode.beginEditCalls;
            final int dirtyBefore = host.document.dirtyCount;
            final int undoBefore = host.undoManager.pos;

            final EditorCommandResult rejected = adapter.execute(request);
            assertEquals(
                    EditorCommandResult.Status.INVALID_STATE,
                    rejected.status(),
                    "FormAnimationView must be rejected for " + label);
            assertEquals(beginBefore, host.editMode.beginEditCalls, "must not open edit transaction for " + label);
            assertEquals(dirtyBefore, host.document.dirtyCount, "must not mark document dirty for " + label);
            assertEquals(undoBefore, host.undoManager.pos, "must not mutate undo stack for " + label);
        }
    }

    @Test
    void parameterSettingsValidationAndWave2ExecutorsRejectFormAnimationViewAcrossAllEightExtendedEntryPoints() {
        final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
        final VerifiedParameterSettingsCommandExecutor parameterSettings = host.parameterSettingsExecutor();
        final VerifiedValidationAndToolsCommandExecutor validationAndTools = host.validationAndToolsExecutor();
        final VerifiedWave2ModelingCommandExecutor wave2 = host.wave2ModelingExecutor();

        final List<Map.Entry<VerifiedParameterizedCommandExecutor, EditorParameterizedRequest>> cases = List.of(
                Map.entry(
                        parameterSettings,
                        new EditorParameterGroupSettingRequest("ParamGroup2", "Brows", "Brow parameters")),
                Map.entry(
                        parameterSettings,
                        new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false)),
                Map.entry(
                        parameterSettings,
                        new EditorMorphTargetConstraintEditRequest(
                                EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f)),
                Map.entry(
                        validationAndTools,
                        new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21)),
                Map.entry(validationAndTools, new EditorShowViewerRequest(true)),
                Map.entry(wave2, new EditorBlendShapeRequest()),
                Map.entry(wave2, new EditorCreateYureRequest(true, "TOP", false)),
                Map.entry(wave2, new EditorTextureAtlasRequest(2048, 2048, "Atlas0")));

        host.formAnimationViewActive = true;
        for (final Map.Entry<VerifiedParameterizedCommandExecutor, EditorParameterizedRequest> entry : cases) {
            final VerifiedParameterizedCommandExecutor executor = entry.getKey();
            final EditorParameterizedRequest request = entry.getValue();
            final int undoBefore = host.undoPosition;
            final int dirtyBefore = host.lastModified;

            assertThrows(
                    VerifiedTypedEditorCommandOperations.InvalidState.class,
                    () -> executor.execute(request, null),
                    "FormAnimationView must throw InvalidState for " + request.commandId());
            assertEquals(undoBefore, host.undoPosition, "must not advance undo for " + request.commandId());
            assertEquals(dirtyBefore, host.lastModified, "must not mark dirty for " + request.commandId());
            assertFalse(host.editing, "must not leave edit mode open for " + request.commandId());
        }
    }

    @Test
    void pasteBlendSettingRejectsFormAnimationViewOnBothV52AndV50Paths() {
        // v5.2+ path
        final VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeHost hostV52 =
                new VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeHost();
        final VerifiedParameterSettingsCommandExecutor executorV52 = hostV52.executorV52("5.3.05");
        VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeApp.instance.formAnimationViewActive = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.InvalidState.class,
                () -> executorV52.execute(new EditorPasteBlendSettingRequest(false, 0.35f), null),
                "pasteBlendSetting (v5.2+) must reject FormAnimationView");

        // v5.0/v5.1 path
        final VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeHost hostV50 =
                new VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeHost();
        final VerifiedParameterSettingsCommandExecutor executorV50 = hostV50.executorV50("5.1.03");
        VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeApp.instance.formAnimationViewActive = true;
        assertThrows(
                VerifiedTypedEditorCommandOperations.InvalidState.class,
                () -> executorV50.execute(new EditorPasteBlendSettingRequest(false, 0.65f), null),
                "pasteBlendSetting (v5.0/v5.1) must reject FormAnimationView");
        assertEquals(0, hostV50.saveCount, "pasteBlendSetting (v5.0/v5.1) must not save on FormAnimationView");
    }

    @Test
    void modelingCommandExecutorsNeverBypassOpenModelingContextOrUseRetiredAliases() throws Exception {
        assertTrue(Files.isDirectory(COMMAND_SOURCE_DIR), "missing command source directory: " + COMMAND_SOURCE_DIR);
        final List<Path> allJavaFiles;
        try (Stream<Path> stream = Files.walk(COMMAND_SOURCE_DIR)) {
            allJavaFiles = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
        assertFalse(allJavaFiles.isEmpty(), "expected command Java source files");

        final List<Path> executorSources = allJavaFiles.stream()
                .filter(path -> {
                    final String name = path.getFileName().toString();
                    return name.startsWith("Verified") && name.endsWith("CommandExecutor.java");
                })
                .toList();

        final Set<String> discoveredExecutorNames = executorSources.stream()
                .map(path -> path.getFileName().toString())
                .collect(java.util.stream.Collectors.toSet());
        for (final String expected : EXPECTED_MODELING_EXECUTORS) {
            assertTrue(
                    discoveredExecutorNames.contains(expected),
                    "expected modeling command executor source missing from scan: " + expected);
        }

        for (final Path source : executorSources) {
            final String fileName = source.getFileName().toString();
            final String content = Files.readString(source);

            if (content.contains("CANVAS_MODELING_VIEW") || content.contains("canvasModelingViewClass")) {
                assertTrue(
                        ALLOWED_DIRECT_MODELING_VIEW_EXECUTORS.contains(fileName),
                        fileName
                                + " must not check CANVAS_MODELING_VIEW directly; route through"
                                + " VerifiedCommandSupport.openModelingContext() so CEViewContext_FormAnimationView"
                                + " is uniformly guarded");
            }

            if (content.contains("openModelingContextAllowingFormAnimationView")) {
                assertTrue(
                        ALLOWED_FORM_ANIMATION_OPT_IN_EXECUTORS.contains(fileName),
                        fileName
                                + " calls openModelingContextAllowingFormAnimationView() but is not in"
                                + " ALLOWED_FORM_ANIMATION_OPT_IN_EXECUTORS");
            }
        }

        for (final Path source : allJavaFiles) {
            final String content = Files.readString(source);
            for (final String retiredAlias : RETIRED_FORM_ANIMATION_ALIASES) {
                assertFalse(
                        content.contains(retiredAlias),
                        source.getFileName()
                                + " references retired form-animation-view alias "
                                + retiredAlias
                                + "; use Aliases.CANVAS_FORM_ANIMATION_VIEW instead");
            }
        }
    }
}
