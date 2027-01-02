package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.GatewayAdapterSurfaceTestFixtures;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceKind;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.test.Stubs;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

/**
 * Exhaustive regression test scanning every public interface in {@code dev.turboism.sdk.cubism.model}
 * against {@link GeneratedSdkDispatcher} and {@link GatewayPermissionPolicy}.
 *
 * <p>Ensures that every read-only model method is classified as read-only in generated dispatch
 * metadata and permitted with {@link PermissionIds#TURBOISM_CUBISM_MODEL_READ} alone, while every
 * mutating method requires {@link PermissionIds#TURBOISM_CUBISM_MODEL_WRITE}.</p>
 */
final class CubismModelGatewayPermissionExhaustiveTest {

    private static final String MODEL_PACKAGE_PATH = "dev/turboism/sdk/cubism/model/";
    private static final String CUBISM_PACKAGE_PATH = "dev/turboism/sdk/cubism/";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> READ_ONLY_PERMISSIONS = Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ);
    private static final Set<String> EDIT_ONLY_PERMISSIONS = Set.of(PermissionIds.TURBOISM_CUBISM_EDIT);
    private static final Set<String> READ_EDIT_PERMISSIONS =
            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_EDIT);
    private static final Set<String> READ_WRITE_PERMISSIONS =
            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
    private static final Set<String> READ_WRITE_EDIT_PERMISSIONS = Set.of(
            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
            PermissionIds.TURBOISM_CUBISM_EDIT);
    private static final Set<String> STANDARD_CUBISM_GATEWAY_PACKAGES = Set.of(
            "dev.turboism.sdk.cubism.animation",
            "dev.turboism.sdk.cubism.core",
            "dev.turboism.sdk.cubism.deformbrush",
            "dev.turboism.sdk.cubism.deformpath",
            "dev.turboism.sdk.cubism.expressionpose",
            "dev.turboism.sdk.cubism.history",
            "dev.turboism.sdk.cubism.mirror",
            "dev.turboism.sdk.cubism.model",
            "dev.turboism.sdk.cubism.motionsync",
            "dev.turboism.sdk.cubism.owdiagnostics",
            "dev.turboism.sdk.cubism.owhitarea",
            "dev.turboism.sdk.cubism.owmodelsettings",
            "dev.turboism.sdk.cubism.owmotion",
            "dev.turboism.sdk.cubism.owpreview",
            "dev.turboism.sdk.cubism.owuserdata",
            "dev.turboism.sdk.cubism.physics",
            "dev.turboism.sdk.cubism.shapecopypaste",
            "dev.turboism.sdk.cubism.skinning",
            "dev.turboism.sdk.cubism.template",
            "dev.turboism.sdk.cubism.tempsnapshot",
            "dev.turboism.sdk.cubism.textureatlas");
    private static final Set<String> SKIPPED_STANDARD_GATEWAY_SIMPLE_NAMES = Set.of(
            "OwnedModel",
            "PhysicsEditorService",
            "TextureAtlasLayoutAlgorithmRegistry",
            "TextureAtlasLayoutService",
            "TextureAtlasPolygonLayoutService");
    private static final Map<Class<?>, String> CUBISM_FACADE_EXPLICIT_EXEMPTIONS = Map.of(
            EditSessionService.class,
            "Explicit CUBISM_EDIT domain covered by PythonSdkGatewaySessionPermissionTest",
            ExternalAppLinkService.class,
            "Explicit EXTERNAL_APP_LINK domain (network/process) covered by PythonSdkGatewaySessionPermissionTest",
            AuthoringTransactionService.class,
            "Explicit AUTHORING_TRANSACTION domain (model.write) covered by PythonSdkGatewaySessionPermissionTest",
            OwProjectService.class,
            "Explicit OW_PROJECT domain (model.read/model.write + file.write) covered by PythonSdkGatewaySessionPermissionTest",
            TextureAtlasLayoutService.class,
            "Texture-atlas layout service skipped from standard loop; covered by dedicated gateway/adapter tests",
            TextureAtlasPolygonLayoutService.class,
            "Texture-atlas polygon layout service skipped from standard loop; covered by dedicated gateway/adapter tests",
            TextureAtlasLayoutAlgorithmRegistry.class,
            "Texture-atlas algorithm contribution registry skipped from standard loop; covered by contribution permission tests");

    /**
     * Explicit allowlist of non-void mutating methods on {@code dev.turboism.sdk.cubism.model}
     * interfaces. All {@code void} methods are automatically treated as mutating; any non-void
     * method outside this set MUST be classified as read-only so newly added getters can never
     * silently require write permission.
     */
    private static final Set<String> NON_VOID_MUTATING_METHODS = Set.of(
            AnimationAttribute.class.getName() + "#applyCurveType",
            AnimationAttribute.class.getName() + "#bakeEvaluated",
            Aliases.class.getName() + "#create",
            AnimationAttribute.class.getName() + "#copyKeyframesFrom",
            AnimationAttribute.class.getName() + "#offsetKeyframes",
            AnimationAttribute.class.getName() + "#quantizeKeyframes",
            AnimationAttribute.class.getName() + "#scaleKeyframeTimes",
            AnimationAttribute.class.getName() + "#setKeyframes",
            AnimationDocument.class.getName() + "#createResourceGroup",
            AnimationDocument.class.getName() + "#createScene",
            AnimationDocument.class.getName() + "#duplicateScene",
            AnimationDocument.class.getName() + "#relinkResource",
            AnimationDocument.class.getName() + "#renameResource",
            AnimationDocument.class.getName() + "#renameResourceGroup",
            AnimationFormAnimation.class.getName() + "#createKeyframe",
            AnimationParameterGroup.class.getName() + "#deleteFrameStepAttribute",
            AnimationParameterGroup.class.getName() + "#getOrCreateFrameStepAttribute",
            AnimationScene.class.getName() + "#addGroupTrack",
            AnimationScene.class.getName() + "#addTrack",
            AnimationScene.class.getName() + "#applyCyclicPhaseOffset",
            AnimationScene.class.getName() + "#applyKeyframeBatch",
            AnimationScene.class.getName() + "#applyTemplate",
            AnimationScene.class.getName() + "#bakeParameterControllers",
            AnimationScene.class.getName() + "#pasteKeysWithCurves",
            AnimationScene.class.getName() + "#previewBakeParameterControllers",
            AnimationScene.class.getName() + "#refreshParameterControllerPreviewCache",
            AnimationScene.class.getName() + "#retimeSelection",
            AnimationTrack.class.getName() + "#addChildGroup",
            AnimationTrack.class.getName() + "#addChildTrack",
            AnimationTrack.class.getName() + "#bakeEyeBlinkToParameters",
            AnimationTrack.class.getName() + "#bakeLipSyncKeyframes",
            AnimationTrack.class.getName() + "#bakeLipSyncToParameters",
            AnimationTrack.class.getName() + "#bakeMotionSyncAsync",
            AnimationTrack.class.getName() + "#loadTemporaryMotionSyncSettings",
            AnimationTrack.class.getName() + "#resetTemporaryMotionSyncTarget",
            AnimationTrack.class.getName() + "#setParameterKeyframes",
            ArtPaths.class.getName() + "#create",
            ArtPaths.class.getName() + "#createBrush",
            ArtPaths.class.getName() + "#setDefaultBrushSetting",
            ArtPaths.class.getName() + "#updateBrush",
            AutoFace.class.getName() + "#adjustMotionSliders",
            CubismModel.class.getName() + "#bakeMotionSync",
            CubismModel.class.getName() + "#bakeMotionSyncAsync",
            CubismModel.class.getName() + "#bakePhysics",
            CubismModel.class.getName() + "#bakePhysicsAsync",
            CubismModel.class.getName() + "#clearHostConflictPolygons",
            CubismModel.class.getName() + "#replaceEffectParameterGroups",
            CubismModel.class.getName() + "#replaceMotionSyncSettings",
            CubismModel.class.getName() + "#setHostConflictPolygonHighlight",
            CubismModel.class.getName() + "#updateHostConflictPolygons",
            Deformer.class.getName() + "#deleteAndReflectToChildren",
            Deformers.class.getName() + "#autoCreate",
            Deformers.class.getName() + "#createRotation",
            Deformers.class.getName() + "#createWarp",
            Drawable.class.getName() + "#autoConnectMesh",
            Drawable.class.getName() + "#autoGenerateMesh",
            Drawable.class.getName() + "#createMorphKeyform",
            Drawable.class.getName() + "#fitMeshContour",
            Drawable.class.getName() + "#resetMesh",
            Drawables.class.getName() + "#create",
            Drawables.class.getName() + "#createHitTest",
            Drawables.class.getName() + "#createManyWithSourceGeometry",
            Drawables.class.getName() + "#createWithSourceGeometry",
            Glues.class.getName() + "#create",
            ModelObjectService.class.getName() + "#create",
            ModelObjectService.class.getName() + "#rename",
            ModelObjectService.class.getName() + "#reparent",
            ModelSelectionService.class.getName() + "#clearSelection",
            ModelSelectionService.class.getName() + "#selectObject",
            ModelSelectionService.class.getName() + "#selectObjects",
            ModelSelectionService.class.getName() + "#selectParameter",
            ModelTextures.class.getName() + "#addTextureAtlas",
            ModelTextures.class.getName() + "#appendTextureAtlasPages",
            ModelTextures.class.getName() + "#bindModelImage",
            ModelTextures.class.getName() + "#generateRawImagesFromTextureAtlas",
            ModelTextures.class.getName() + "#rebindModelImage",
            ModelTextures.class.getName() + "#rebindTextureAtlasRegion",
            ModelTextures.class.getName() + "#registerImageAndBind",
            ModelTextures.class.getName() + "#registerImageAndRebind",
            ModelTextures.class.getName() + "#replaceRawImagePsd",
            ModelTextures.class.getName() + "#switchModelImageRawSource",
            ModelTextures.class.getName() + "#updateModelImageLayerInputs",
            ParameterControllers.class.getName() + "#bake",
            ParameterControllers.class.getName() + "#convertToLineController",
            ParameterControllers.class.getName() + "#previewBake",
            ParameterControllers.class.getName() + "#refreshPreviewCache",
            ParameterControllers.class.getName() + "#reverseLineControllerDirection",
            ParameterControllers.class.getName() + "#splitLineController",
            ParameterControllers.class.getName() + "#upsertPoint",
            ParameterGroups.class.getName() + "#addGroup",
            Parameters.class.getName() + "#copy",
            Parameters.class.getName() + "#create",
            Parameters.class.getName() + "#createMany",
            PartPackageService.class.getName() + "#exportParts",
            PartPackageService.class.getName() + "#importParts",
            Parts.class.getName() + "#add",
            Parts.class.getName() + "#copy",
            Parts.class.getName() + "#create",
            Parts.class.getName() + "#createMany",
            Parts.class.getName() + "#exportPackage",
            Parts.class.getName() + "#importPackage",
            RotationChainPoseService.class.getName() + "#solveFk",
            RotationChainPoseService.class.getName() + "#solveIk",
            RotationDeformer.class.getName() + "#addRotationParameter");

    private static final Set<Class<?>> CORE_MODEL_INTERFACES = Set.of(
            CubismModel.class,
            Part.class,
            Parts.class,
            Drawable.class,
            Drawables.class,
            Deformer.class,
            Deformers.class,
            WarpDeformer.class,
            RotationDeformer.class,
            Parameter.class,
            Parameters.class,
            Glue.class,
            Glues.class);

    private static final SdkValueBridge EXACT_CLASS_BRIDGE = new ExactClassScoringBridge();

    @Test
    void everyPublicCubismModelInterfaceMethodMatchesGeneratedReadOnlyMetadataAndPolicy() throws Exception {
        final List<Class<?>> modelInterfaces = discoverPublicModelInterfaces();
        assertTrue(
                modelInterfaces.containsAll(CORE_MODEL_INTERFACES),
                "Discovered interfaces must include all 13 core Cubism model interfaces");

        int verifiedReadOnly = 0;
        int verifiedMutating = 0;
        final List<String> failures = new ArrayList<>();

        for (final Class<?> iface : modelInterfaces) {
            final Object proxy = stubProxy(iface);
            final Method[] declared = iface.getDeclaredMethods();
            java.util.Arrays.sort(
                    declared, Comparator.comparing(Method::getName).thenComparingInt(Method::getParameterCount));
            for (final Method method : declared) {
                if (!Modifier.isPublic(method.getModifiers())
                        || Modifier.isStatic(method.getModifiers())
                        || method.isSynthetic()
                        || method.isBridge()) {
                    continue;
                }
                final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                        iface.getName(), method.getName(), method.getParameterTypes(), EXACT_CLASS_BRIDGE);
                if (methodId < 0) {
                    failures.add("Missing dispatch entry for " + signature(iface, method));
                    continue;
                }
                final boolean dispatchReadOnly = GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId);
                final boolean zeroArgAutoCloseableClose = AutoCloseable.class.isAssignableFrom(iface)
                        && "close".equals(method.getName())
                        && method.getParameterCount() == 0
                        && method.getReturnType() == void.class;
                if (zeroArgAutoCloseableClose) {
                    verifiedReadOnly++;
                    if (dispatchReadOnly) {
                        failures.add("Void terminal close() classified as readOnly=true: " + signature(iface, method));
                        continue;
                    }
                    try {
                        GatewayPermissionPolicy.checkReceiverPermissions(
                                proxy,
                                method.getName(),
                                method.getParameterCount(),
                                dispatchReadOnly,
                                READ_ONLY_PERMISSIONS,
                                true);
                    } catch (CubismPermissionException unexpected) {
                        failures.add("AutoCloseable close() denied with MODEL_READ alone: "
                                + signature(iface, method)
                                + " ("
                                + unexpected.getMessage()
                                + ")");
                    }
                    continue;
                }
                final boolean expectedMutating = method.getReturnType() == void.class
                        || NON_VOID_MUTATING_METHODS.contains(iface.getName() + "#" + method.getName());

                if (expectedMutating) {
                    verifiedMutating++;
                    if (dispatchReadOnly) {
                        failures.add("Mutating method classified as readOnly=true: " + signature(iface, method));
                        continue;
                    }
                    try {
                        GatewayPermissionPolicy.checkReceiverPermissions(
                                proxy,
                                method.getName(),
                                method.getParameterCount(),
                                dispatchReadOnly,
                                READ_ONLY_PERMISSIONS,
                                true);
                        failures.add("Mutating method allowed without MODEL_WRITE: " + signature(iface, method));
                    } catch (CubismPermissionException expectedDenied) {
                        // Expected
                    }
                    try {
                        GatewayPermissionPolicy.checkReceiverPermissions(
                                proxy,
                                method.getName(),
                                method.getParameterCount(),
                                dispatchReadOnly,
                                READ_WRITE_PERMISSIONS,
                                true);
                    } catch (CubismPermissionException unexpected) {
                        failures.add("Mutating method denied even with MODEL_WRITE: "
                                + signature(iface, method)
                                + " ("
                                + unexpected.getMessage()
                                + ")");
                    }
                } else {
                    verifiedReadOnly++;
                    if (!dispatchReadOnly) {
                        failures.add("Read-only method classified as readOnly=false: " + signature(iface, method));
                        continue;
                    }
                    try {
                        GatewayPermissionPolicy.checkReceiverPermissions(
                                proxy,
                                method.getName(),
                                method.getParameterCount(),
                                dispatchReadOnly,
                                READ_ONLY_PERMISSIONS,
                                true);
                    } catch (CubismPermissionException unexpected) {
                        failures.add("Read-only method denied with MODEL_READ alone: "
                                + signature(iface, method)
                                + " ("
                                + unexpected.getMessage()
                                + ")");
                    }
                }
            }
        }

        assertTrue(
                failures.isEmpty(),
                "Cubism model gateway permission mismatches (" + failures.size() + "):\n"
                        + String.join("\n", failures));
        assertTrue(
                verifiedReadOnly >= 210,
                "Expected at least 210 verified read-only methods across cubism.model interfaces, found "
                        + verifiedReadOnly);
        assertTrue(
                verifiedMutating >= 100,
                "Expected at least 100 verified mutating methods across cubism.model interfaces, found "
                        + verifiedMutating);
    }

    @Test
    void verbPrefixedReadOnlyGettersAndFailClosedEdgeCasesAreEnforced() throws Exception {
        // Explicit spot checks for verb-prefixed read-only model methods
        assertReadOnlyAllowed(BlendShapeOperations.class, "editBaseParameters", float.class);
        assertReadOnlyAllowed(CubismModel.class, "editLevel");
        assertReadOnlyAllowed(
                CubismModel.class, "exportMoc", dev.turboism.sdk.cubism.model.CubismMocExportSettings.class);
        assertReadOnlyAllowed(Part.class, "editColor");
        assertReadOnlyAllowed(Part.class, "enableDrawOrderGroup");
        assertReadOnlyAllowed(ModelTextures.class, "exportRawImagePsd", dev.turboism.sdk.cubism.id.RawImageId.class);
        assertReadOnlyAllowed(AnimationScene.class, "exportMotionFile");
        assertReadOnlyAllowed(AnimationScene.class, "lockMarker");
        assertReadOnlyAllowed(AnimationScene.class, "startFrame");
        assertReadOnlyAllowed(AnimationTrack.class, "startFrame");
        assertReadOnlyAllowed(AutoYureConfig.class, "syncLeftRight");
        assertReadOnlyAllowed(YureDeformConfig.class, "scalePercentX");
        assertReadOnlyAllowed(YureDeformConfig.class, "scalePercentY");

        // Non-void mutating methods remain blocked without MODEL_WRITE
        assertMutatingBlockedWithoutWrite(Drawable.class, "autoGenerateMesh", String.class);
        assertMutatingBlockedWithoutWrite(
                Drawable.class, "autoGenerateMesh", dev.turboism.sdk.cubism.model.NativeAutoMeshOptions.class);
        assertMutatingBlockedWithoutWrite(Drawable.class, "fitMeshContour");
        assertMutatingBlockedWithoutWrite(Drawable.class, "autoConnectMesh");
        assertMutatingBlockedWithoutWrite(Drawable.class, "resetMesh");
        assertMutatingBlockedWithoutWrite(AnimationAttribute.class, "offsetKeyframes", int.class);
        assertMutatingBlockedWithoutWrite(AnimationAttribute.class, "quantizeKeyframes", int.class);

        // Fail-closed bitset bounds checks
        assertFalse(GeneratedSdkDispatcher.INSTANCE.isReadOnly(-1));
        assertFalse(GeneratedSdkDispatcher.INSTANCE.isReadOnly(GeneratedSdkDispatcher.MEMBER_COUNT));
        assertFalse(GeneratedSdkDispatcher.INSTANCE.isReadOnly(Integer.MAX_VALUE));

        // Object read methods remain permitted with MODEL_READ alone
        final Object modelProxy = stubProxy(CubismModel.class);
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                modelProxy, "equals", 1, false, READ_ONLY_PERMISSIONS, true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                modelProxy, "hashCode", 0, false, READ_ONLY_PERMISSIONS, true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                modelProxy, "toString", 0, false, READ_ONLY_PERMISSIONS, true));

        // Declared zero-arg terminal verbs remain permitted without write access
        final Object editSessionProxy = stubProxy(EditSession.class);
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                editSessionProxy, "close", 0, false, READ_ONLY_PERMISSIONS, true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                editSessionProxy, "cancel", 0, false, READ_ONLY_PERMISSIONS, true));

        // Unmapped / invalid method on Cubism receiver fails closed without MODEL_WRITE
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        modelProxy, "", 0, false, READ_ONLY_PERMISSIONS, true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        modelProxy, "unknownFutureWrite", 0, false, READ_ONLY_PERMISSIONS, true));
    }

    @Test
    void everyPublicCubismPackageTypeMatchesManifestAndGatewayPolicy() throws Exception {
        final ManifestIndex manifest = loadReadOnlyManifest();
        final List<Class<?>> cubismTypes = discoverPublicCubismTypes();
        final Set<String> discoveredPackages = new HashSet<>();
        for (final Class<?> type : cubismTypes) {
            discoveredPackages.add(type.getPackageName());
        }
        final Set<String> requiredPackages = Set.of(
                "dev.turboism.sdk.cubism.model",
                "dev.turboism.sdk.cubism.motionsync",
                "dev.turboism.sdk.cubism.owmotion",
                "dev.turboism.sdk.cubism.owuserdata",
                "dev.turboism.sdk.cubism.physics",
                "dev.turboism.sdk.cubism.textureatlas",
                "dev.turboism.sdk.cubism.backup",
                "dev.turboism.sdk.cubism.deformbrush",
                "dev.turboism.sdk.cubism.tempsnapshot",
                "dev.turboism.sdk.cubism.filechooser");
        assertTrue(
                discoveredPackages.containsAll(requiredPackages),
                "Discovered Cubism packages must cover all target subpackages; missing: "
                        + requiredPackages.stream()
                                .filter(p -> !discoveredPackages.contains(p))
                                .toList());

        final Set<String> standardCubismGatewayPackages = STANDARD_CUBISM_GATEWAY_PACKAGES;

        int verifiedAdmittedMethods = 0;
        int verifiedPolicyChecks = 0;
        final List<String> failures = new ArrayList<>();

        for (final Class<?> type : cubismTypes) {
            final String ownerInternal = type.getName().replace('.', '/');
            final boolean isValueType = type.isRecord() || type.isEnum();
            final boolean isPureBuilder = type.getName().endsWith("$Builder")
                    && !type.isInterface()
                    && !isValueType
                    && !AutoCloseable.class.isAssignableFrom(type);
            final Method[] declared = type.getDeclaredMethods();
            java.util.Arrays.sort(
                    declared, Comparator.comparing(Method::getName).thenComparingInt(Method::getParameterCount));

            final Object proxy = type.isInterface()
                            && standardCubismGatewayPackages.contains(type.getPackageName())
                            && !type.isSealed()
                    ? stubProxy(type)
                    : null;

            for (final Method method : declared) {
                if (!Modifier.isPublic(method.getModifiers())
                        || Modifier.isStatic(method.getModifiers())
                        || method.isSynthetic()
                        || method.isBridge()) {
                    continue;
                }
                final String descriptor = jvmMethodDescriptor(method);
                final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(
                        type.getName() + "#" + method.getName() + ":" + descriptor + ":M");
                if (methodId < 0) {
                    continue;
                }
                verifiedAdmittedMethods++;
                final boolean dispatchReadOnly = GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId);
                final Boolean manifestReadOnly = manifest.lookup(ownerInternal, method.getName(), descriptor);

                final boolean expectedReadOnly;
                if (method.getReturnType() == void.class) {
                    expectedReadOnly = false;
                } else if (method.getReturnType() == Registration.class && !isValueType) {
                    expectedReadOnly = false;
                } else if (manifestReadOnly != null) {
                    expectedReadOnly = manifestReadOnly;
                } else if (isValueType) {
                    expectedReadOnly = true;
                } else if (isPureBuilder) {
                    expectedReadOnly = true;
                } else {
                    failures.add("Unclassified non-void Cubism method missing from manifest: "
                            + ownerInternal
                            + "#"
                            + method.getName()
                            + descriptor);
                    continue;
                }

                if (dispatchReadOnly != expectedReadOnly) {
                    failures.add("GeneratedSdkDispatcher.isReadOnly mismatch for "
                            + ownerInternal
                            + "#"
                            + method.getName()
                            + descriptor
                            + ": expected="
                            + expectedReadOnly
                            + " actual="
                            + dispatchReadOnly);
                    continue;
                }

                if (proxy != null) {
                    final boolean zeroArgTerminal = method.getParameterCount() == 0
                            && (AutoCloseable.class.isAssignableFrom(type) && "close".equals(method.getName()));
                    if (zeroArgTerminal) {
                        continue;
                    }
                    // Skip services with independent ServiceGate mappings (e.g. PhysicsEditorService)
                    if (SKIPPED_STANDARD_GATEWAY_SIMPLE_NAMES.contains(type.getSimpleName())) {
                        continue;
                    }
                    verifiedPolicyChecks++;
                    final boolean isDeformBrush = type.getSimpleName().equals("DeformBrushService");
                    final boolean isTempSnapshot = type.getSimpleName().equals("ModelingTempSnapshotService");
                    final boolean isModelReadOrEditService = isDeformBrush || isTempSnapshot;
                    if (expectedReadOnly) {
                        try {
                            GatewayPermissionPolicy.checkReceiverPermissions(
                                    proxy,
                                    method.getName(),
                                    method.getParameterCount(),
                                    dispatchReadOnly,
                                    READ_ONLY_PERMISSIONS,
                                    true);
                        } catch (CubismPermissionException unexpected) {
                            failures.add("Read-only Cubism method denied with MODEL_READ: "
                                    + type.getName()
                                    + "#"
                                    + method.getName()
                                    + descriptor
                                    + " ("
                                    + unexpected.getMessage()
                                    + ")");
                        }
                        if (isModelReadOrEditService
                                && !(method.getParameterCount() == 0 && "isAvailable".equals(method.getName()))) {
                            try {
                                GatewayPermissionPolicy.checkReceiverPermissions(
                                        proxy,
                                        method.getName(),
                                        method.getParameterCount(),
                                        dispatchReadOnly,
                                        EDIT_ONLY_PERMISSIONS,
                                        true);
                                failures.add(type.getSimpleName()
                                        + " read method allowed with CUBISM_EDIT alone: "
                                        + type.getName()
                                        + "#"
                                        + method.getName()
                                        + descriptor);
                            } catch (CubismPermissionException expectedDenied) {
                                if (!expectedDenied.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ)) {
                                    failures.add(type.getSimpleName()
                                            + " read denial did not reference MODEL_READ: "
                                            + type.getName()
                                            + "#"
                                            + method.getName()
                                            + descriptor
                                            + " ("
                                            + expectedDenied.getMessage()
                                            + ")");
                                }
                            }
                        }
                    } else {
                        try {
                            GatewayPermissionPolicy.checkReceiverPermissions(
                                    proxy,
                                    method.getName(),
                                    method.getParameterCount(),
                                    dispatchReadOnly,
                                    READ_ONLY_PERMISSIONS,
                                    true);
                            failures.add("Mutating Cubism method allowed without required write permission: "
                                    + type.getName()
                                    + "#"
                                    + method.getName()
                                    + descriptor);
                        } catch (CubismPermissionException expectedDenied) {
                            if (isModelReadOrEditService
                                    && !expectedDenied.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT)) {
                                failures.add(type.getSimpleName()
                                        + " write denial did not reference CUBISM_EDIT: "
                                        + type.getName()
                                        + "#"
                                        + method.getName()
                                        + descriptor
                                        + " ("
                                        + expectedDenied.getMessage()
                                        + ")");
                            }
                        }
                        final boolean requiresCubismEdit = type.getSimpleName().equals("SkinningService")
                                || type.getSimpleName().equals("DeformPathService")
                                || isModelReadOrEditService;
                        if (requiresCubismEdit) {
                            try {
                                GatewayPermissionPolicy.checkReceiverPermissions(
                                        proxy,
                                        method.getName(),
                                        method.getParameterCount(),
                                        dispatchReadOnly,
                                        READ_WRITE_PERMISSIONS,
                                        true);
                                failures.add("Mutating Cubism edit method allowed without CUBISM_EDIT: "
                                        + type.getName()
                                        + "#"
                                        + method.getName()
                                        + descriptor);
                            } catch (CubismPermissionException expectedDenied) {
                                // Expected: SkinningService/DeformPathService/DeformBrushService/
                                // ModelingTempSnapshotService writes require TURBOISM_CUBISM_EDIT
                            }
                        }
                        final Set<String> grantedWritePermissions = isModelReadOrEditService
                                ? EDIT_ONLY_PERMISSIONS
                                : (requiresCubismEdit ? READ_WRITE_EDIT_PERMISSIONS : READ_WRITE_PERMISSIONS);
                        try {
                            GatewayPermissionPolicy.checkReceiverPermissions(
                                    proxy,
                                    method.getName(),
                                    method.getParameterCount(),
                                    dispatchReadOnly,
                                    grantedWritePermissions,
                                    true);
                        } catch (CubismPermissionException unexpected) {
                            failures.add("Mutating Cubism method denied with required write permissions: "
                                    + type.getName()
                                    + "#"
                                    + method.getName()
                                    + descriptor
                                    + " ("
                                    + unexpected.getMessage()
                                    + ")");
                        }
                        if (isModelReadOrEditService) {
                            try {
                                GatewayPermissionPolicy.checkReceiverPermissions(
                                        proxy,
                                        method.getName(),
                                        method.getParameterCount(),
                                        dispatchReadOnly,
                                        READ_EDIT_PERMISSIONS,
                                        true);
                            } catch (CubismPermissionException unexpected) {
                                failures.add(type.getSimpleName()
                                        + " write method denied with MODEL_READ + CUBISM_EDIT: "
                                        + type.getName()
                                        + "#"
                                        + method.getName()
                                        + descriptor
                                        + " ("
                                        + unexpected.getMessage()
                                        + ")");
                            }
                        }
                    }
                }
            }
        }

        assertTrue(
                failures.isEmpty(),
                "Full Cubism package permission/manifest mismatches (" + failures.size() + "):\n"
                        + String.join("\n", failures));
        assertTrue(
                verifiedAdmittedMethods >= 1_200,
                "Expected at least 1200 verified admitted Cubism methods, found " + verifiedAdmittedMethods);
        assertTrue(
                verifiedPolicyChecks >= 400,
                "Expected at least 400 verified Cubism gateway policy checks, found " + verifiedPolicyChecks);
    }

    @Test
    void runtimeAdaptersAndNarrowedGatewaySessionAlignOnAllDriftFixes() throws Exception {
        // 1. Runtime adapter alignment: CubismFacadeImpl, PermissionCheckedAnimationDocument,
        //    and RuntimeTextureAtlasEditorSession
        final CubismFacadeImpl readOnlyFacade = GatewayAdapterSurfaceTestFixtures.newCubismFacade(
                List.of(Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "test", "test")));
        final CubismFacadeImpl readWriteFacade = GatewayAdapterSurfaceTestFixtures.newCubismFacade(List.of(
                Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "test", "test"),
                Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "test", "test"),
                Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "test", "test"),
                Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "test", "test")));

        final MotionSyncService.OwAudioControlRequest audioControl =
                new MotionSyncService.OwAudioControlRequest(MotionSyncService.OwAudioControlAction.STOP, null, null);
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyFacade.motionSync().controlOwAudio(audioControl));
        assertPassesPermissionGate(() -> readWriteFacade.motionSync().controlOwAudio(audioControl));

        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyFacade.owMotions().previewPlay("m1"));
        assertPassesPermissionGate(() -> readWriteFacade.owMotions().previewPlay("m1"));
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyFacade.owMotions().previewStop());
        assertPassesPermissionGate(() -> readWriteFacade.owMotions().previewStop());

        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyFacade.owUserData().unloadUserData());
        assertPassesPermissionGate(() -> readWriteFacade.owUserData().unloadUserData());

        final PhysicsSimulatorService.SimulationRequest dryRunSimRequest =
                new PhysicsSimulatorService.SimulationRequest(List.of(), 1, 1.0f, false);
        assertPassesPermissionGate(() -> readOnlyFacade.physicsSimulator().simulate(dryRunSimRequest));
        final PhysicsSimulatorService.SimulationRequest writeBackSimRequest =
                new PhysicsSimulatorService.SimulationRequest(List.of(), 1, 1.0f, true);
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyFacade.physicsSimulator().simulate(writeBackSimRequest));
        assertPassesPermissionGate(() -> readWriteFacade.physicsSimulator().simulate(writeBackSimRequest));
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyFacade.physicsSimulator().cleanInvalidParameters());
        assertPassesPermissionGate(() -> readWriteFacade.physicsSimulator().cleanInvalidParameters());

        final AnimationResourceEntry relinkedEntry = new AnimationResourceEntry(
                "res-1",
                "Relinked",
                Optional.empty(),
                Optional.empty(),
                AnimationResourceKind.MODEL,
                Optional.empty(),
                false,
                false,
                List.of());
        final AnimationDocument delegateDoc = (AnimationDocument) Proxy.newProxyInstance(
                AnimationDocument.class.getClassLoader(),
                new Class<?>[] {AnimationDocument.class},
                (p, m, a) -> switch (m.getName()) {
                    case "animationName" -> "TestAnim";
                    case "relinkResource" -> relinkedEntry;
                    default -> null;
                });
        final UserFileHandle dummyFileHandle = (UserFileHandle) Proxy.newProxyInstance(
                UserFileHandle.class.getClassLoader(), new Class<?>[] {UserFileHandle.class}, (p, m, a) -> null);
        final AnimationDocument readOnlyAnimDoc =
                GatewayAdapterSurfaceTestFixtures.newPermissionCheckedAnimationDocument(readOnlyFacade, delegateDoc);
        final AnimationDocument readWriteAnimDoc =
                GatewayAdapterSurfaceTestFixtures.newPermissionCheckedAnimationDocument(readWriteFacade, delegateDoc);
        assertThrows(CubismPermissionException.class, () -> readOnlyAnimDoc.relinkResource("res-1", dummyFileHandle));
        assertEquals(relinkedEntry, readWriteAnimDoc.relinkResource("res-1", dummyFileHandle));

        // Pure in-memory exports pass permission checks on read-only CubismFacadeImpl
        assertPassesPermissionGate(() -> readOnlyFacade.motionSync().exportPresetsXml());
        assertPassesPermissionGate(() -> readOnlyFacade.motionSync().exportPresetsJson(List.of()));
        assertNotNull(readOnlyFacade.motionSync().exportMotionSyncJson());
        assertPassesPermissionGate(() -> readOnlyFacade.physicsSimulator().exportPresetsXml());
        assertPassesPermissionGate(() -> readOnlyFacade.physicsSimulator().exportPhysicsJson(true));

        // Descriptor-level overload distinction on MotionSyncService#exportMotionSyncJson
        final int exportMemId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                MotionSyncService.class.getName(), "exportMotionSyncJson", new Class<?>[0], EXACT_CLASS_BRIDGE);
        final int exportFileId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                MotionSyncService.class.getName(),
                "exportMotionSyncJson",
                new Class<?>[] {UserFileHandle.class},
                EXACT_CLASS_BRIDGE);
        assertTrue(exportMemId >= 0 && exportFileId >= 0);
        assertTrue(GeneratedSdkDispatcher.INSTANCE.isReadOnly(exportMemId));
        assertFalse(GeneratedSdkDispatcher.INSTANCE.isReadOnly(exportFileId));

        // RuntimeTextureAtlasEditorSession#confirmEditor is mutating
        final RuntimeTextureAtlasEditorSession atlasSession = RuntimeTextureAtlasEditorSession.unavailable();
        final int confirmEditorId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                TextureAtlasEditorSession.class.getName(), "confirmEditor", new Class<?>[0], EXACT_CLASS_BRIDGE);
        assertTrue(confirmEditorId >= 0);
        assertFalse(GeneratedSdkDispatcher.INSTANCE.isReadOnly(confirmEditorId));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        atlasSession, "confirmEditor", 0, false, READ_ONLY_PERMISSIONS, true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                atlasSession, "confirmEditor", 0, false, READ_WRITE_PERMISSIONS, true));

        // 2. Narrowed PythonSdkGatewaySession (TURBOISM_CUBISM_MODEL_READ only) using GeneratedSdkDispatcher
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final String ownerId = "exec:cubism-drift-test";
            handles.openBucket(ownerId, scope);
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "test", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST, "test", "test")))
                    .build();
            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    ownerId,
                    callerContext,
                    READ_ONLY_PERMISSIONS,
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long animDocHandle = handles.register(ownerId, readOnlyAnimDoc, AnimationDocument.class.getName());
            final long motionSyncHandle =
                    handles.register(ownerId, readOnlyFacade.motionSync(), MotionSyncService.class.getName());
            final long owMotionHandle =
                    handles.register(ownerId, readOnlyFacade.owMotions(), OwMotionService.class.getName());
            final long owUserDataHandle =
                    handles.register(ownerId, readOnlyFacade.owUserData(), OwUserDataService.class.getName());
            final long atlasHandle = handles.register(ownerId, atlasSession, TextureAtlasEditorSession.class.getName());
            final long physicsHandle = handles.register(
                    ownerId, readOnlyFacade.physicsSimulator(), PhysicsSimulatorService.class.getName());
            final long builderHandle = handles.register(
                    ownerId,
                    CubismMocExportSettings.builder(0.0f, 0.0f, 100.0f),
                    CubismMocExportSettings.Builder.class.getName());
            final BackupLifecycleEvent.BeforeVeto beforeVeto = BackupLifecycleEvent.BeforeVeto.openCallback(
                            "manual-backup")
                    .event();
            final long beforeVetoHandle =
                    handles.register(ownerId, beforeVeto, BackupLifecycleEvent.BeforeVeto.class.getName());

            // All 6 mutating methods are rejected with CubismPermissionException
            final int relinkId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    AnimationDocument.class.getName(),
                    "relinkResource",
                    new Class<?>[] {String.class, UserFileHandle.class},
                    EXACT_CLASS_BRIDGE);
            final int controlAudioId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    MotionSyncService.class.getName(),
                    "controlOwAudio",
                    new Class<?>[] {MotionSyncService.OwAudioControlRequest.class},
                    EXACT_CLASS_BRIDGE);
            final int previewPlayId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    OwMotionService.class.getName(), "previewPlay", new Class<?>[] {String.class}, EXACT_CLASS_BRIDGE);
            final int previewStopId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    OwMotionService.class.getName(), "previewStop", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int unloadUserDataId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    OwUserDataService.class.getName(), "unloadUserData", new Class<?>[0], EXACT_CLASS_BRIDGE);

            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(relinkId, animDocHandle, List.of("res-1", Map.of())));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(controlAudioId, motionSyncHandle, List.of(Map.of())));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(previewPlayId, owMotionHandle, List.of("motion-1")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(previewStopId, owMotionHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(unloadUserDataId, owUserDataHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(confirmEditorId, atlasHandle, List.of()));

            // All in-memory exports, Builder#exportType, and BeforeVeto#trigger succeed with MODEL_READ alone
            final int msExportXmlId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    MotionSyncService.class.getName(), "exportPresetsXml", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int msExportJsonId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    MotionSyncService.class.getName(),
                    "exportPresetsJson",
                    new Class<?>[] {List.class},
                    EXACT_CLASS_BRIDGE);
            final int physExportXmlId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    PhysicsSimulatorService.class.getName(), "exportPresetsXml", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int physExportJsonId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    PhysicsSimulatorService.class.getName(),
                    "exportPhysicsJson",
                    new Class<?>[] {boolean.class},
                    EXACT_CLASS_BRIDGE);
            final int exportTypeId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    CubismMocExportSettings.Builder.class.getName(),
                    "exportType",
                    new Class<?>[] {CubismMocExportType.class},
                    EXACT_CLASS_BRIDGE);
            final int triggerId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    BackupLifecycleEvent.BeforeVeto.class.getName(), "trigger", new Class<?>[0], EXACT_CLASS_BRIDGE);

            assertPassesPermissionGate(() -> readOnlySession.handleInvoke(msExportXmlId, motionSyncHandle, List.of()));
            assertPassesPermissionGate(
                    () -> readOnlySession.handleInvoke(msExportJsonId, motionSyncHandle, List.of(List.of())));
            assertNotNull(readOnlySession.handleInvoke(exportMemId, motionSyncHandle, List.of()));
            assertPassesPermissionGate(() -> readOnlySession.handleInvoke(physExportXmlId, physicsHandle, List.of()));
            assertPassesPermissionGate(
                    () -> readOnlySession.handleInvoke(physExportJsonId, physicsHandle, List.of(Boolean.TRUE)));
            assertNotNull(
                    readOnlySession.handleInvoke(exportTypeId, builderHandle, List.of(CubismMocExportType.SDK.name())));
            assertEquals("manual-backup", readOnlySession.handleInvoke(triggerId, beforeVetoHandle, List.of()));

            // FileChooserHistoryService read-only getters succeed in a read-only session (no write permissions)
            final PythonSdkGatewaySession fileChooserReadSession = new PythonSdkGatewaySession(
                    ownerId,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long fcHandle = handles.register(
                    ownerId, FileChooserHistoryService.unavailable(), FileChooserHistoryService.class.getName());
            final int exportRecentDirId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    FileChooserHistoryService.class.getName(),
                    "exportRecentDirectory",
                    new Class<?>[0],
                    EXACT_CLASS_BRIDGE);
            final int exportSepEnabledId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    FileChooserHistoryService.class.getName(),
                    "exportSeparationEnabled",
                    new Class<?>[0],
                    EXACT_CLASS_BRIDGE);
            assertTrue(GeneratedSdkDispatcher.INSTANCE.isReadOnly(exportRecentDirId));
            assertTrue(GeneratedSdkDispatcher.INSTANCE.isReadOnly(exportSepEnabledId));
            assertDoesNotThrow(() -> fileChooserReadSession.handleInvoke(exportRecentDirId, fcHandle, List.of()));
            assertEquals(Boolean.FALSE, fileChooserReadSession.handleInvoke(exportSepEnabledId, fcHandle, List.of()));

            // DeformBrushService: end-to-end alignment between CubismFacadeImpl.deformBrush() and
            // narrowed PythonSdkGatewaySession across {MODEL_READ}, {EDIT}, and {MODEL_READ, EDIT}.
            final CubismFacadeImpl editOnlyFacade = GatewayAdapterSurfaceTestFixtures.newCubismFacade(
                    List.of(Stubs.permission(PermissionIds.TURBOISM_CUBISM_EDIT, "test", "test")));
            final CubismFacadeImpl readEditFacade = GatewayAdapterSurfaceTestFixtures.newCubismFacade(List.of(
                    Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "test", "test"),
                    Stubs.permission(PermissionIds.TURBOISM_CUBISM_EDIT, "test", "test")));
            final DeformBrushSettingsUpdate brushUpdate =
                    DeformBrushSettingsUpdate.builder().size(42.0f).build();

            // Java facade baseline: {MODEL_READ}
            assertFalse(readOnlyFacade.deformBrush().isAvailable());
            assertNotNull(readOnlyFacade.deformBrush().capabilities());
            assertPassesPermissionGate(() -> readOnlyFacade.deformBrush().read(DeformBrushKind.DEFORM));
            assertNotNull(readOnlyFacade.deformBrush().readAll());
            final CubismPermissionException javaReadOnlyUpdateEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.deformBrush().update(DeformBrushKind.DEFORM, brushUpdate));
            assertTrue(javaReadOnlyUpdateEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException javaReadOnlyShapeEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.deformBrush().setShape(DeformBrushKind.DEFORM, DeformBrushShape.SQUARE));
            assertTrue(javaReadOnlyShapeEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException javaReadOnlyRotationEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.deformBrush().setRotationDegrees(DeformBrushKind.DEFORM, 15.0f));
            assertTrue(javaReadOnlyRotationEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));

            // Java facade baseline: {EDIT}
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlyFacade.deformBrush().isAvailable());
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlyFacade.deformBrush().capabilities());
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlyFacade.deformBrush().read(DeformBrushKind.DEFORM));
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlyFacade.deformBrush().readAll());
            assertPassesPermissionGate(() -> editOnlyFacade.deformBrush().update(DeformBrushKind.DEFORM, brushUpdate));
            assertPassesPermissionGate(
                    () -> editOnlyFacade.deformBrush().setShape(DeformBrushKind.DEFORM, DeformBrushShape.SQUARE));
            assertPassesPermissionGate(
                    () -> editOnlyFacade.deformBrush().setRotationDegrees(DeformBrushKind.DEFORM, 15.0f));

            // Java facade baseline: {MODEL_READ, EDIT}
            assertFalse(readEditFacade.deformBrush().isAvailable());
            assertNotNull(readEditFacade.deformBrush().capabilities());
            assertPassesPermissionGate(() -> readEditFacade.deformBrush().read(DeformBrushKind.DEFORM));
            assertNotNull(readEditFacade.deformBrush().readAll());
            assertPassesPermissionGate(() -> readEditFacade.deformBrush().update(DeformBrushKind.DEFORM, brushUpdate));
            assertPassesPermissionGate(
                    () -> readEditFacade.deformBrush().setShape(DeformBrushKind.DEFORM, DeformBrushShape.SQUARE));
            assertPassesPermissionGate(
                    () -> readEditFacade.deformBrush().setRotationDegrees(DeformBrushKind.DEFORM, 15.0f));

            // Narrowed PythonSdkGatewaySession alignment
            final int facadeDeformBrushId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    CubismFacade.class.getName(), "deformBrush", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int brushIsAvailableId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(), "isAvailable", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int brushCapabilitiesId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(), "capabilities", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int brushReadId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(),
                    "read",
                    new Class<?>[] {DeformBrushKind.class},
                    EXACT_CLASS_BRIDGE);
            final int brushReadAllId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(), "readAll", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int brushUpdateId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(),
                    "update",
                    new Class<?>[] {DeformBrushKind.class, DeformBrushSettingsUpdate.class},
                    EXACT_CLASS_BRIDGE);
            final int brushSetShapeId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(),
                    "setShape",
                    new Class<?>[] {DeformBrushKind.class, DeformBrushShape.class},
                    EXACT_CLASS_BRIDGE);
            final int brushSetRotationId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    DeformBrushService.class.getName(),
                    "setRotationDegrees",
                    new Class<?>[] {DeformBrushKind.class, float.class},
                    EXACT_CLASS_BRIDGE);
            final long brushUpdateHandle =
                    handles.register(ownerId, brushUpdate, DeformBrushSettingsUpdate.class.getName());
            final Map<String, Object> brushUpdateRef = Map.of("$h", brushUpdateHandle);

            // Session with {MODEL_READ} only
            final long readOnlyFacadeHandle = handles.register(ownerId, readOnlyFacade, CubismFacade.class.getName());
            final long readOnlyBrushHandle =
                    extractHandleId(readOnlySession.handleInvoke(facadeDeformBrushId, readOnlyFacadeHandle, List.of()));
            assertEquals(
                    Boolean.FALSE, readOnlySession.handleInvoke(brushIsAvailableId, readOnlyBrushHandle, List.of()));
            assertNotNull(readOnlySession.handleInvoke(brushCapabilitiesId, readOnlyBrushHandle, List.of()));
            assertPassesPermissionGate(() -> readOnlySession.handleInvoke(
                    brushReadId, readOnlyBrushHandle, List.of(DeformBrushKind.DEFORM.name())));
            assertNotNull(readOnlySession.handleInvoke(brushReadAllId, readOnlyBrushHandle, List.of()));
            final CubismPermissionException gwReadOnlyUpdateEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(
                            brushUpdateId,
                            readOnlyBrushHandle,
                            List.of(DeformBrushKind.DEFORM.name(), brushUpdateRef)));
            assertTrue(gwReadOnlyUpdateEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException gwReadOnlyShapeEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(
                            brushSetShapeId,
                            readOnlyBrushHandle,
                            List.of(DeformBrushKind.DEFORM.name(), DeformBrushShape.SQUARE.name())));
            assertTrue(gwReadOnlyShapeEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException gwReadOnlyRotationEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(
                            brushSetRotationId, readOnlyBrushHandle, List.of(DeformBrushKind.DEFORM.name(), 15.0f)));
            assertTrue(gwReadOnlyRotationEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));

            // Session with {EDIT} only (no MODEL_READ, no MODEL_WRITE)
            final PluginContext editOnlyCallerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(Stubs.permission(PermissionIds.TURBOISM_CUBISM_EDIT, "test", "test")))
                    .build();
            final PythonSdkGatewaySession editOnlySession = new PythonSdkGatewaySession(
                    ownerId,
                    editOnlyCallerContext,
                    EDIT_ONLY_PERMISSIONS,
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long editOnlyFacadeHandle = handles.register(ownerId, editOnlyFacade, CubismFacade.class.getName());
            final long editOnlyBrushHandle =
                    extractHandleId(editOnlySession.handleInvoke(facadeDeformBrushId, editOnlyFacadeHandle, List.of()));
            final CubismPermissionException gwEditOnlyCapEx = assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlySession.handleInvoke(brushCapabilitiesId, editOnlyBrushHandle, List.of()));
            assertTrue(gwEditOnlyCapEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            final CubismPermissionException gwEditOnlyReadEx = assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlySession.handleInvoke(
                            brushReadId, editOnlyBrushHandle, List.of(DeformBrushKind.DEFORM.name())));
            assertTrue(gwEditOnlyReadEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            final CubismPermissionException gwEditOnlyReadAllEx = assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlySession.handleInvoke(brushReadAllId, editOnlyBrushHandle, List.of()));
            assertTrue(gwEditOnlyReadAllEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            assertPassesPermissionGate(() -> editOnlySession.handleInvoke(
                    brushUpdateId, editOnlyBrushHandle, List.of(DeformBrushKind.DEFORM.name(), brushUpdateRef)));
            assertPassesPermissionGate(() -> editOnlySession.handleInvoke(
                    brushSetShapeId,
                    editOnlyBrushHandle,
                    List.of(DeformBrushKind.DEFORM.name(), DeformBrushShape.SQUARE.name())));
            assertPassesPermissionGate(() -> editOnlySession.handleInvoke(
                    brushSetRotationId, editOnlyBrushHandle, List.of(DeformBrushKind.DEFORM.name(), 15.0f)));

            // Session with {MODEL_READ, EDIT} (no MODEL_WRITE)
            final PluginContext readEditCallerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "test", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_EDIT, "test", "test")))
                    .build();
            final PythonSdkGatewaySession readEditSession = new PythonSdkGatewaySession(
                    ownerId,
                    readEditCallerContext,
                    READ_EDIT_PERMISSIONS,
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long readEditFacadeHandle = handles.register(ownerId, readEditFacade, CubismFacade.class.getName());
            final long readEditBrushHandle =
                    extractHandleId(readEditSession.handleInvoke(facadeDeformBrushId, readEditFacadeHandle, List.of()));
            assertEquals(
                    Boolean.FALSE, readEditSession.handleInvoke(brushIsAvailableId, readEditBrushHandle, List.of()));
            assertNotNull(readEditSession.handleInvoke(brushCapabilitiesId, readEditBrushHandle, List.of()));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(
                    brushReadId, readEditBrushHandle, List.of(DeformBrushKind.DEFORM.name())));
            assertNotNull(readEditSession.handleInvoke(brushReadAllId, readEditBrushHandle, List.of()));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(
                    brushUpdateId, readEditBrushHandle, List.of(DeformBrushKind.DEFORM.name(), brushUpdateRef)));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(
                    brushSetShapeId,
                    readEditBrushHandle,
                    List.of(DeformBrushKind.DEFORM.name(), DeformBrushShape.SQUARE.name())));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(
                    brushSetRotationId, readEditBrushHandle, List.of(DeformBrushKind.DEFORM.name(), 15.0f)));

            // Fail-closed check: unknown future DeformBrushService method requires CUBISM_EDIT
            final Object deformBrushProxy = stubProxy(DeformBrushService.class);
            final CubismPermissionException unknownMethodEx = assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            deformBrushProxy, "unknownFutureWrite", 0, false, READ_ONLY_PERMISSIONS, true));
            assertTrue(unknownMethodEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                    deformBrushProxy, "unknownFutureWrite", 0, false, EDIT_ONLY_PERMISSIONS, true));
            // CubismFacade#deformBrush denies sessions lacking both MODEL_READ and EDIT
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            readOnlyFacade,
                            "deformBrush",
                            0,
                            true,
                            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            true));

            // ModelingTempSnapshotService: end-to-end alignment between CubismFacadeImpl.tempSnapshots() and
            // narrowed PythonSdkGatewaySession across {MODEL_READ}, {EDIT}, and {MODEL_READ, EDIT}.
            // Java facade baseline: {MODEL_READ}
            assertFalse(readOnlyFacade.tempSnapshots().isAvailable());
            assertNotNull(readOnlyFacade.tempSnapshots().state());
            final CubismPermissionException javaTempReadOnlySaveEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.tempSnapshots().save(0));
            assertTrue(javaTempReadOnlySaveEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException javaTempReadOnlyShowEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.tempSnapshots().show(0));
            assertTrue(javaTempReadOnlyShowEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException javaTempReadOnlyToggleEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.tempSnapshots().toggle(0));
            assertTrue(javaTempReadOnlyToggleEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException javaTempReadOnlyHideEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyFacade.tempSnapshots().hide());
            assertTrue(javaTempReadOnlyHideEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));

            // Java facade baseline: {EDIT}
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlyFacade.tempSnapshots().isAvailable());
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlyFacade.tempSnapshots().state());
            assertPassesPermissionGate(() -> editOnlyFacade.tempSnapshots().save(0));
            assertPassesPermissionGate(() -> editOnlyFacade.tempSnapshots().show(0));
            assertPassesPermissionGate(() -> editOnlyFacade.tempSnapshots().toggle(0));
            assertPassesPermissionGate(() -> editOnlyFacade.tempSnapshots().hide());

            // Java facade baseline: {MODEL_READ, EDIT}
            assertFalse(readEditFacade.tempSnapshots().isAvailable());
            assertNotNull(readEditFacade.tempSnapshots().state());
            assertPassesPermissionGate(() -> readEditFacade.tempSnapshots().save(0));
            assertPassesPermissionGate(() -> readEditFacade.tempSnapshots().show(0));
            assertPassesPermissionGate(() -> readEditFacade.tempSnapshots().toggle(0));
            assertPassesPermissionGate(() -> readEditFacade.tempSnapshots().hide());

            // Narrowed PythonSdkGatewaySession alignment for ModelingTempSnapshotService
            final int facadeTempSnapshotsId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    CubismFacade.class.getName(), "tempSnapshots", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int tempIsAvailableId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ModelingTempSnapshotService.class.getName(), "isAvailable", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int tempStateId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ModelingTempSnapshotService.class.getName(), "state", new Class<?>[0], EXACT_CLASS_BRIDGE);
            final int tempSaveId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ModelingTempSnapshotService.class.getName(),
                    "save",
                    new Class<?>[] {int.class},
                    EXACT_CLASS_BRIDGE);
            final int tempShowId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ModelingTempSnapshotService.class.getName(),
                    "show",
                    new Class<?>[] {int.class},
                    EXACT_CLASS_BRIDGE);
            final int tempToggleId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ModelingTempSnapshotService.class.getName(),
                    "toggle",
                    new Class<?>[] {int.class},
                    EXACT_CLASS_BRIDGE);
            final int tempHideId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ModelingTempSnapshotService.class.getName(), "hide", new Class<?>[0], EXACT_CLASS_BRIDGE);

            // Session with {MODEL_READ} only
            final long readOnlyTempHandle = extractHandleId(
                    readOnlySession.handleInvoke(facadeTempSnapshotsId, readOnlyFacadeHandle, List.of()));
            assertEquals(Boolean.FALSE, readOnlySession.handleInvoke(tempIsAvailableId, readOnlyTempHandle, List.of()));
            assertNotNull(readOnlySession.handleInvoke(tempStateId, readOnlyTempHandle, List.of()));
            final CubismPermissionException gwTempReadOnlySaveEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(tempSaveId, readOnlyTempHandle, List.of(0)));
            assertTrue(gwTempReadOnlySaveEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException gwTempReadOnlyShowEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(tempShowId, readOnlyTempHandle, List.of(0)));
            assertTrue(gwTempReadOnlyShowEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException gwTempReadOnlyToggleEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(tempToggleId, readOnlyTempHandle, List.of(0)));
            assertTrue(gwTempReadOnlyToggleEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            final CubismPermissionException gwTempReadOnlyHideEx = assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(tempHideId, readOnlyTempHandle, List.of()));
            assertTrue(gwTempReadOnlyHideEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));

            // Session with {EDIT} only (no MODEL_READ, no MODEL_WRITE)
            final long editOnlyTempHandle = extractHandleId(
                    editOnlySession.handleInvoke(facadeTempSnapshotsId, editOnlyFacadeHandle, List.of()));
            final CubismPermissionException gwTempEditOnlyStateEx = assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlySession.handleInvoke(tempStateId, editOnlyTempHandle, List.of()));
            assertTrue(gwTempEditOnlyStateEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            assertPassesPermissionGate(() -> editOnlySession.handleInvoke(tempSaveId, editOnlyTempHandle, List.of(0)));
            assertPassesPermissionGate(() -> editOnlySession.handleInvoke(tempShowId, editOnlyTempHandle, List.of(0)));
            assertPassesPermissionGate(
                    () -> editOnlySession.handleInvoke(tempToggleId, editOnlyTempHandle, List.of(0)));
            assertPassesPermissionGate(() -> editOnlySession.handleInvoke(tempHideId, editOnlyTempHandle, List.of()));

            // Session with {MODEL_READ, EDIT} (no MODEL_WRITE)
            final long readEditTempHandle = extractHandleId(
                    readEditSession.handleInvoke(facadeTempSnapshotsId, readEditFacadeHandle, List.of()));
            assertEquals(Boolean.FALSE, readEditSession.handleInvoke(tempIsAvailableId, readEditTempHandle, List.of()));
            assertNotNull(readEditSession.handleInvoke(tempStateId, readEditTempHandle, List.of()));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(tempSaveId, readEditTempHandle, List.of(0)));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(tempShowId, readEditTempHandle, List.of(0)));
            assertPassesPermissionGate(
                    () -> readEditSession.handleInvoke(tempToggleId, readEditTempHandle, List.of(0)));
            assertPassesPermissionGate(() -> readEditSession.handleInvoke(tempHideId, readEditTempHandle, List.of()));

            // Fail-closed check: unknown future ModelingTempSnapshotService method requires CUBISM_EDIT
            final Object tempSnapshotProxy = stubProxy(ModelingTempSnapshotService.class);
            final CubismPermissionException tempUnknownMethodEx = assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            tempSnapshotProxy, "unknownFutureWrite", 0, false, READ_ONLY_PERMISSIONS, true));
            assertTrue(tempUnknownMethodEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
            assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                    tempSnapshotProxy, "unknownFutureWrite", 0, false, EDIT_ONLY_PERMISSIONS, true));

            // Non-model-read permissions (e.g. PARAMETER_READ) are denied by tempSnapshots() and state()
            final CubismPermissionException paramReadStateEx = assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            tempSnapshotProxy,
                            "state",
                            0,
                            true,
                            Set.of(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ),
                            true));
            assertTrue(paramReadStateEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            final CubismPermissionException tempFacadeWriteOnlyEx = assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            readOnlyFacade,
                            "tempSnapshots",
                            0,
                            true,
                            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            true));
            assertTrue(tempFacadeWriteOnlyEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            final CubismPermissionException tempFacadeParamReadEx = assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            readOnlyFacade,
                            "tempSnapshots",
                            0,
                            true,
                            Set.of(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ),
                            true));
            assertTrue(tempFacadeParamReadEx.getMessage().contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
        } finally {
            scope.close();
        }
    }

    @Test
    void everyCubismFacadeServiceIsCoveredByGatewayPolicyOrExplicitExemption() {
        final List<Class<?>> discovered = discoverCubismFacadeServiceInterfaces(CubismFacade.class);
        assertFalse(discovered.isEmpty(), "Expected CubismFacade to expose public dev.turboism.sdk.cubism.* services");
        assertTrue(
                discovered.contains(ModelingTempSnapshotService.class),
                "Expected ModelingTempSnapshotService to be discovered on CubismFacade");

        final List<String> missing = findUncoveredCubismFacadeServices(
                CubismFacade.class,
                STANDARD_CUBISM_GATEWAY_PACKAGES,
                SKIPPED_STANDARD_GATEWAY_SIMPLE_NAMES,
                CUBISM_FACADE_EXPLICIT_EXEMPTIONS);
        assertTrue(
                missing.isEmpty(),
                "Uncovered CubismFacade service interfaces missing from standardCubismGatewayPackages or explicit exemptions:\n"
                        + String.join("\n", missing));

        for (final Map.Entry<Class<?>, String> exemption : CUBISM_FACADE_EXPLICIT_EXEMPTIONS.entrySet()) {
            assertTrue(
                    discovered.contains(exemption.getKey()),
                    "Stale CubismFacade explicit exemption not found on CubismFacade: "
                            + exemption.getKey().getName());
            assertTrue(
                    exemption.getValue() != null && !exemption.getValue().isBlank(),
                    "CubismFacade explicit exemption must document a non-blank reason: "
                            + exemption.getKey().getName());
        }

        // Guard self-check 1: removing a registered service package must fail with missing type & package
        final Set<String> withoutTempSnapshot = new HashSet<>(STANDARD_CUBISM_GATEWAY_PACKAGES);
        withoutTempSnapshot.remove("dev.turboism.sdk.cubism.tempsnapshot");
        final List<String> missingAfterRemoval = findUncoveredCubismFacadeServices(
                CubismFacade.class,
                withoutTempSnapshot,
                SKIPPED_STANDARD_GATEWAY_SIMPLE_NAMES,
                CUBISM_FACADE_EXPLICIT_EXEMPTIONS);
        assertTrue(
                missingAfterRemoval.stream()
                        .anyMatch(entry -> entry.contains(ModelingTempSnapshotService.class.getName())
                                && entry.contains("dev.turboism.sdk.cubism.tempsnapshot")),
                "Expected guard to report ModelingTempSnapshotService when package is removed, got: "
                        + missingAfterRemoval);

        // Guard self-check 2: synthetic facade exposing an unregistered Cubism service interface must fail
        final List<String> syntheticMissing =
                findUncoveredCubismFacadeServices(SyntheticUncoveredCubismFacade.class, Set.of(), Set.of(), Map.of());
        assertTrue(
                syntheticMissing.stream()
                        .anyMatch(entry -> entry.contains(ModelingTempSnapshotService.class.getName())
                                && entry.contains("dev.turboism.sdk.cubism.tempsnapshot")),
                "Expected guard to fail on unregistered synthetic CubismFacade service, got: " + syntheticMissing);
    }

    private interface SyntheticUncoveredCubismFacade {
        ModelingTempSnapshotService unregisteredTempSnapshots();
    }

    private static List<Class<?>> discoverCubismFacadeServiceInterfaces(final Class<?> facadeInterface) {
        final Set<Class<?>> services = new java.util.LinkedHashSet<>();
        final Method[] methods = facadeInterface.getMethods();
        java.util.Arrays.sort(methods, Comparator.comparing(Method::getName));
        for (final Method method : methods) {
            if (!Modifier.isPublic(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers())
                    || method.getParameterCount() != 0
                    || method.isSynthetic()
                    || method.isBridge()) {
                continue;
            }
            final Class<?> returnType = method.getReturnType();
            if (returnType.isInterface()
                    && Modifier.isPublic(returnType.getModifiers())
                    && !returnType.isEnum()
                    && !returnType.isRecord()
                    && returnType.getName().startsWith("dev.turboism.sdk.cubism.")) {
                services.add(returnType);
            }
        }
        return List.copyOf(services);
    }

    private static List<String> findUncoveredCubismFacadeServices(
            final Class<?> facadeInterface,
            final Set<String> standardPackages,
            final Set<String> skippedSimpleNames,
            final Map<Class<?>, String> explicitExemptions) {
        final List<String> uncovered = new ArrayList<>();
        for (final Class<?> serviceType : discoverCubismFacadeServiceInterfaces(facadeInterface)) {
            final boolean coveredByStandardLoop = standardPackages.contains(serviceType.getPackageName())
                    && !skippedSimpleNames.contains(serviceType.getSimpleName());
            final boolean coveredByExemption = explicitExemptions.containsKey(serviceType);
            if (!coveredByStandardLoop && !coveredByExemption) {
                uncovered.add(serviceType.getName() + " (package=" + serviceType.getPackageName() + ")");
            }
        }
        return uncovered;
    }

    private static long extractHandleId(final Object wireValue) {
        assertTrue(wireValue instanceof Map<?, ?>, "Expected wire handle map, got: " + wireValue);
        final Object rawId = ((Map<?, ?>) wireValue).get("$h");
        assertTrue(rawId instanceof Number, "Expected numeric $h handle id, got: " + rawId);
        return ((Number) rawId).longValue();
    }

    private static void assertReadOnlyAllowed(final Class<?> iface, final String methodName, final Class<?>... params) {
        final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                iface.getName(), methodName, params, EXACT_CLASS_BRIDGE);
        assertTrue(methodId >= 0, "Expected dispatch methodId for " + iface.getName() + "#" + methodName);
        assertTrue(
                GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId),
                "Expected isReadOnly=true for " + iface.getName() + "#" + methodName);
        final Object proxy = stubProxy(iface);
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                proxy, methodName, params.length, true, READ_ONLY_PERMISSIONS, true));
    }

    private static void assertMutatingBlockedWithoutWrite(
            final Class<?> iface, final String methodName, final Class<?>... params) {
        final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                iface.getName(), methodName, params, EXACT_CLASS_BRIDGE);
        assertTrue(methodId >= 0, "Expected dispatch methodId for " + iface.getName() + "#" + methodName);
        assertFalse(
                GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId),
                "Expected isReadOnly=false for " + iface.getName() + "#" + methodName);
        final Object proxy = stubProxy(iface);
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        proxy, methodName, params.length, false, READ_ONLY_PERMISSIONS, true));
    }

    private static List<Class<?>> discoverPublicModelInterfaces() throws Exception {
        final List<Class<?>> interfaces = new ArrayList<>();
        for (final Class<?> cls : discoverPublicTypesUnder(MODEL_PACKAGE_PATH)) {
            if (cls.isInterface()) {
                interfaces.add(cls);
            }
        }
        return interfaces;
    }

    private static List<Class<?>> discoverPublicCubismTypes() throws Exception {
        return discoverPublicTypesUnder(CUBISM_PACKAGE_PATH);
    }

    private static List<Class<?>> discoverPublicTypesUnder(final String packagePath) throws Exception {
        final URI codeLocation = CubismModel.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI();
        final Path root = Path.of(codeLocation);
        final List<String> classNames = new ArrayList<>();
        if (Files.isDirectory(root)) {
            final Path pkgDir = root.resolve(packagePath);
            try (var stream = Files.walk(pkgDir)) {
                stream.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                    final String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
                    if (rel.startsWith(packagePath) && !rel.endsWith("/package-info.class")) {
                        classNames.add(rel.substring(0, rel.length() - ".class".length())
                                .replace('/', '.'));
                    }
                });
            }
        } else {
            try (JarFile jar = new JarFile(root.toFile())) {
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final String name = entries.nextElement().getName();
                    if (name.startsWith(packagePath)
                            && name.endsWith(".class")
                            && !name.endsWith("/package-info.class")) {
                        classNames.add(name.substring(0, name.length() - ".class".length())
                                .replace('/', '.'));
                    }
                }
            }
        }
        classNames.sort(String::compareTo);
        final List<Class<?>> types = new ArrayList<>();
        final ClassLoader loader = CubismModel.class.getClassLoader();
        for (final String className : classNames) {
            final Class<?> cls = Class.forName(className, false, loader);
            if (!cls.isAnnotation() && !cls.isSynthetic() && isGloballyPublic(cls)) {
                types.add(cls);
            }
        }
        return types;
    }

    private static ManifestIndex loadReadOnlyManifest() throws Exception {
        Path manifestPath = Path.of("scripts/python-sdk-read-only-manifest.json");
        if (!Files.isRegularFile(manifestPath)) {
            manifestPath = Path.of("../scripts/python-sdk-read-only-manifest.json");
        }
        assertTrue(
                Files.isRegularFile(manifestPath), "Read-only manifest not found at " + manifestPath.toAbsolutePath());
        final JsonNode root = JSON.readTree(manifestPath.toFile());
        final Map<String, Boolean> byOwnerMethod = new HashMap<>();
        final Map<String, Boolean> byOwnerMethodDesc = new HashMap<>();

        final dev.turboism.permissions.SdkPermissionPolicyContract policy =
                dev.turboism.permissions.SdkPermissionPolicyContract.loadDefault();
        for (final dev.turboism.permissions.SdkPermissionPolicyContract.ServicePolicy svc :
                policy.servicesByApi().values()) {
            final String owner = svc.api().getName().replace('.', '/');
            for (final dev.turboism.permissions.ServiceGate row : svc.serviceGateRows()) {
                byOwnerMethod.put(
                        owner + "#" + row.method(), row.access() != dev.turboism.permissions.ServiceGate.Access.WRITE);
            }
        }
        for (final dev.turboism.permissions.SdkPermissionPolicyContract.CubismEntityPolicy entity :
                policy.cubismEntitiesByApi().values()) {
            final String owner = entity.api().getName().replace('.', '/');
            for (final dev.turboism.permissions.SdkPermissionPolicyContract.CubismEntityMethodPolicy mp :
                    entity.methods()) {
                byOwnerMethod.put(
                        owner + "#" + mp.method(),
                        mp.access() == dev.turboism.permissions.ServiceGate.Access.READ || mp.readOnlyProbe());
            }
        }

        for (final JsonNode entry : root.path("entries")) {
            final String owner = entry.path("owner").asText();
            final String method = entry.path("method").asText();
            final boolean readOnly = entry.path("readOnly").asBoolean();
            if (entry.hasNonNull("descriptor")) {
                byOwnerMethodDesc.put(
                        owner + "#" + method + entry.path("descriptor").asText(), readOnly);
            } else {
                byOwnerMethod.put(owner + "#" + method, readOnly);
            }
        }
        return new ManifestIndex(byOwnerMethod, byOwnerMethodDesc);
    }

    private static String jvmMethodDescriptor(final Method method) {
        final StringBuilder sb = new StringBuilder("(");
        for (final Class<?> param : method.getParameterTypes()) {
            sb.append(jvmTypeDescriptor(param));
        }
        sb.append(')').append(jvmTypeDescriptor(method.getReturnType()));
        return sb.toString();
    }

    private static String jvmTypeDescriptor(final Class<?> type) {
        if (type == void.class) return "V";
        if (type == boolean.class) return "Z";
        if (type == byte.class) return "B";
        if (type == char.class) return "C";
        if (type == short.class) return "S";
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        if (type.isArray()) return "[" + jvmTypeDescriptor(type.getComponentType());
        return "L" + type.getName().replace('.', '/') + ";";
    }

    private record ManifestIndex(Map<String, Boolean> byOwnerMethod, Map<String, Boolean> byOwnerMethodDesc) {
        Boolean lookup(final String ownerInternal, final String methodName, final String descriptor) {
            final Boolean exact = byOwnerMethodDesc.get(ownerInternal + "#" + methodName + descriptor);
            if (exact != null) {
                return exact;
            }
            return byOwnerMethod.get(ownerInternal + "#" + methodName);
        }
    }

    private static void assertPassesPermissionGate(final org.junit.jupiter.api.function.Executable action)
            throws Exception {
        try {
            action.execute();
        } catch (UnsupportedOperationException | IllegalStateException expectedUnavailableDelegate) {
            // Permission gate passed and delegated to the unavailable service stub.
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new AssertionError("Unexpected throwable", t);
        }
    }

    private static boolean isGloballyPublic(final Class<?> cls) {
        Class<?> cur = cls;
        while (cur != null) {
            if (!Modifier.isPublic(cur.getModifiers())) {
                return false;
            }
            cur = cur.getEnclosingClass();
        }
        return true;
    }

    private static Object stubProxy(final Class<?> iface) {
        if (iface == ModelObjectCreateRequest.class) {
            return new ModelObjectCreateRequest.Part("test", Optional.empty());
        }
        if (iface == MotionSyncSettings.MappingDetail.class) {
            return new MotionSyncSettings.InfluencyDetail("A", 1.0f, 1.0f, false);
        }
        if (iface == AnimationTrackAssetBinding.class) {
            return new AnimationTrackAssetBinding.TextAsset("test");
        }
        if (iface == AnimationKeyframeBatchOperation.class) {
            return new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-1", 0);
        }
        if (iface == Deformer.OriginalShape.class) {
            return new Deformer.OriginalShape.Warp(
                    List.of(), Optional.empty(), true, Deformer.OriginalShape.CreationMethod.MANUAL, true, 0, 0);
        }
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> null);
    }

    private static String signature(final Class<?> iface, final Method method) {
        return iface.getSimpleName() + "#" + method.getName() + "/" + method.getParameterCount();
    }

    private static final class ExactClassScoringBridge implements SdkValueBridge {

        @Override
        public <T> T fromWire(final Object wireValue, final Class<T> targetType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object fromWire(final Object wireValue, final SdkTypeDescriptor targetType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object toWire(final Object javaValue) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int compatibilityScore(final Object wireValue, final Class<?> targetType) {
            return wireValue == targetType ? 100 : -1;
        }
    }
}
