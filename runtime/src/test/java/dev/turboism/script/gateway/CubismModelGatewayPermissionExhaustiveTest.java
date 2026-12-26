package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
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
    private static final Set<String> READ_ONLY_PERMISSIONS = Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ);
    private static final Set<String> READ_WRITE_PERMISSIONS =
            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);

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
            AnimationDocument.class.getName() + "#renameResource",
            AnimationDocument.class.getName() + "#renameResourceGroup",
            AnimationFormAnimation.class.getName() + "#createKeyframe",
            AnimationScene.class.getName() + "#addGroupTrack",
            AnimationScene.class.getName() + "#addTrack",
            AnimationScene.class.getName() + "#applyKeyframeBatch",
            AnimationScene.class.getName() + "#applyTemplate",
            AnimationTrack.class.getName() + "#addChildGroup",
            AnimationTrack.class.getName() + "#addChildTrack",
            AnimationTrack.class.getName() + "#setParameterKeyframes",
            ArtPaths.class.getName() + "#create",
            ArtPaths.class.getName() + "#createBrush",
            ArtPaths.class.getName() + "#setDefaultBrushSetting",
            ArtPaths.class.getName() + "#updateBrush",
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
            Drawables.class.getName() + "#createManyWithSourceGeometry",
            Drawables.class.getName() + "#createWithSourceGeometry",
            Glues.class.getName() + "#create",
            ModelObjectService.class.getName() + "#create",
            ModelObjectService.class.getName() + "#rename",
            ModelObjectService.class.getName() + "#reparent",
            ModelTextures.class.getName() + "#addTextureAtlas",
            ModelTextures.class.getName() + "#appendTextureAtlasPages",
            ModelTextures.class.getName() + "#bindModelImage",
            ModelTextures.class.getName() + "#rebindModelImage",
            ModelTextures.class.getName() + "#rebindTextureAtlasRegion",
            ModelTextures.class.getName() + "#registerImageAndBind",
            ModelTextures.class.getName() + "#replaceRawImagePsd",
            ParameterControllers.class.getName() + "#convertToLineController",
            ParameterControllers.class.getName() + "#previewBake",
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
        final URI codeLocation = CubismModel.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI();
        final Path root = Path.of(codeLocation);
        final List<String> classNames = new ArrayList<>();
        if (Files.isDirectory(root)) {
            final Path pkgDir = root.resolve(MODEL_PACKAGE_PATH);
            try (var stream = Files.walk(pkgDir)) {
                stream.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                    final String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
                    if (rel.startsWith(MODEL_PACKAGE_PATH) && !rel.endsWith("/package-info.class")) {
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
                    if (name.startsWith(MODEL_PACKAGE_PATH)
                            && name.endsWith(".class")
                            && !name.endsWith("/package-info.class")) {
                        classNames.add(name.substring(0, name.length() - ".class".length())
                                .replace('/', '.'));
                    }
                }
            }
        }
        classNames.sort(String::compareTo);
        final List<Class<?>> interfaces = new ArrayList<>();
        final ClassLoader loader = CubismModel.class.getClassLoader();
        for (final String className : classNames) {
            final Class<?> cls = Class.forName(className, false, loader);
            if (cls.isInterface() && !cls.isAnnotation() && !cls.isSynthetic() && isGloballyPublic(cls)) {
                interfaces.add(cls);
            }
        }
        return interfaces;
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
