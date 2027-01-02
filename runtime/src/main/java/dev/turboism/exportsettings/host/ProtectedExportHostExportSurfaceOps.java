package dev.turboism.exportsettings.host;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.adapter.cubism.editor.EditorMocExportBundleLayout;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.exportsettings.orchestration.ProtectedExportSurfacePort;
import dev.turboism.exportsettings.watermark.ProtectedExportTextureEncoder;
import dev.turboism.exportsettings.watermark.ProtectedExportTexturePage;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Native export and file-cache half of {@link VerifiedProtectedExportHostOperations}: export
 * dialog identity, the export driver's re-driven native entry point, the {@code Function2}
 * completion proxy, and the forced file-handle release that lets staging replace a locked file.
 *
 * <p>Package-private: these are host members the orchestrator reaches through the operations
 * facade, never a public surface. Every access resolves through
 * {@link VerifiedMemberResolver}, so a mismatched host fails closed.</p>
 */
final class ProtectedExportHostExportSurfaceOps {

    private static final String TABLE = "protected-export";
    private static final String EXPORT_CALLBACK_VALUE = "exportCallback";
    private static final String DEFAULT_EXPORT_CALLBACK = "kotlin/jvm/functions/Function2";
    private static final java.util.Set<String> REVIEWED_VERSIONS =
            TargetClassTable.load(TABLE).keySet();

    private final VerifiedMemberResolver resolver;
    private final GeneratedProtectedExportCallSites handles;
    private final EditorMocExportAccess mocExportAccess;

    /** Binds the native export surface to one exact-version resolver. */
    ProtectedExportHostExportSurfaceOps(final VerifiedMemberResolver resolver) {
        this(resolver, null);
    }

    /** Binds the native export surface and optional programmatic MOC exporter. */
    ProtectedExportHostExportSurfaceOps(
            final VerifiedMemberResolver resolver, final EditorMocExportAccess mocExportAccess) {
        this(
                resolver,
                GeneratedProtectedExportCallSites.bind(Objects.requireNonNull(resolver, "resolver")),
                mocExportAccess);
    }

    ProtectedExportHostExportSurfaceOps(
            final VerifiedMemberResolver resolver,
            final GeneratedProtectedExportCallSites handles,
            final EditorMocExportAccess mocExportAccess) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.mocExportAccess = mocExportAccess;
    }

    // ------------------------------------------------------------------
    // Export dialog identity + native re-drive
    // ------------------------------------------------------------------

    boolean isExportDialog(final Object owner) {
        return handles.dialogClass().isInstance(owner);
    }

    Object dialogModelSource(final Object dialogOwner) {
        if (!isExportDialog(dialogOwner)) {
            return null;
        }
        return handles.dialogModelSource().read(dialogOwner);
    }

    Object exportDriver() {
        return handles.driverInstance().readStatic();
    }

    void invokeNativeExport(
            final Object driver, final Object modelSource, final Object frame, final Object completionCallback) {
        if (driver == null || !handles.driverClass().isInstance(driver)) {
            throw new IllegalStateException("export driver is not the verified driver type");
        }
        handles.driverExport()
                .invoke(
                        driver,
                        Objects.requireNonNull(modelSource, "modelSource"),
                        frame,
                        Objects.requireNonNull(completionCallback, "completionCallback"));
    }

    Object newExportCompletionProxy(final BiConsumer<File, List<String>> callback) {
        Objects.requireNonNull(callback, "callback");
        // The reviewed protected-export host table declares the Kotlin callback interface per
        // release (Function1 on 5.0.x, Function2 on 5.1.00+); the verified export descriptor
        // pins the same interface as the callback parameter type.
        final String cubismVersion = resolver.cubismVersion();
        final String callbackInternalName = REVIEWED_VERSIONS.contains(cubismVersion)
                ? TargetClassTable.value(TABLE, cubismVersion, EXPORT_CALLBACK_VALUE)
                : DEFAULT_EXPORT_CALLBACK;
        final String callbackBinaryName = callbackInternalName.replace('/', '.');
        final ClassLoader hostLoader = resolver.hostClassLoader();
        try {
            final Class<?> callbackInterface = HostClassCache.load(hostLoader, callbackBinaryName, false);
            if (!callbackInterface.isInterface()) {
                throw new IllegalStateException("host export callback is not an interface: " + callbackBinaryName);
            }
            final InvocationHandler handler = (proxy, method, arguments) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "toString" -> "ProtectedExportCompletion";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == (arguments == null ? null : arguments[0]);
                        default -> null;
                    };
                }
                if (!Modifier.isAbstract(method.getModifiers())) {
                    return null;
                }
                final File file =
                        arguments != null && arguments.length > 0 && arguments[0] instanceof File f ? f : null;
                final List<String> outputs = new ArrayList<>();
                if (arguments != null && arguments.length > 1 && arguments[1] instanceof List<?> list) {
                    for (Object entry : list) {
                        if (entry instanceof String path) {
                            outputs.add(path);
                        }
                    }
                }
                callback.accept(file, List.copyOf(outputs));
                return null;
            };
            return Proxy.newProxyInstance(hostLoader, new Class<?>[] {callbackInterface}, handler);
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException(
                    "host export callback interface is unavailable: " + callbackBinaryName, failure);
        }
    }

    /**
     * Extracts the MOC3 bytes, JSON sidecars, and raw ARGB texture arrays from the host model
     * without performing any filesystem writes or PNG encoding.
     */
    CubismMocExport exportMocInMemoryProgrammatically(
            final Object modelSource, final Object modelInstance, final String modelStem, final boolean includePhysics)
            throws IOException {
        return exportMocInMemoryProgrammatically(modelSource, modelInstance, modelStem, null, includePhysics);
    }

    CubismMocExport exportMocInMemoryProgrammatically(
            final Object modelSource,
            final Object modelInstance,
            final String modelStem,
            final String mocFileName,
            final boolean includePhysics)
            throws IOException {
        if (mocExportAccess == null) {
            throw new IllegalStateException("Programmatic MOC export access is not configured.");
        }
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(modelInstance, "modelInstance");
        Objects.requireNonNull(modelStem, "modelStem");
        final CubismMocExportSettings settings = new CubismMocExportSettings(
                0f, 0f, 100f, false, false, false, false, false, false, Optional.empty(), true, includePhysics);
        return mocExportAccess.exportMoc(modelStem, mocFileName, modelSource, modelInstance, settings);
    }

    /**
     * Materializes {@code .moc3} and JSON sidecars from an in-memory {@link CubismMocExport} into
     * {@code stagedMocFile}'s staging directory while keeping texture pages in memory as dirty
     * {@link ProtectedExportTexturePage} buffers for hardening and deferred parallel PNG encoding.
     */
    static ProtectedExportSurfacePort.StagedMocBundle stageInMemoryExport(
            final CubismMocExport export, final File stagedMocFile) throws IOException {
        Objects.requireNonNull(export, "export");
        Objects.requireNonNull(stagedMocFile, "stagedMocFile");
        final Path mocPath = stagedMocFile.toPath().toAbsolutePath().normalize();
        final Path stagingDir = mocPath.getParent();
        if (stagingDir == null) {
            throw new IOException("Staged MOC path has no parent directory: " + mocPath);
        }
        Files.createDirectories(stagingDir);
        final String stem = modelStemFromMocFile(stagedMocFile);
        final EditorMocExportBundleLayout layout =
                EditorMocExportBundleLayout.fromExport(stem, stagedMocFile.getName(), export);
        final List<String> written = new ArrayList<>();
        Files.write(mocPath, export.moc3());
        written.add(mocPath.toString());

        final List<ProtectedExportTexturePage> texturePages =
                new ArrayList<>(export.textures().size());
        final List<String> texturePaths = layout.texturePaths();
        if (!export.textures().isEmpty()) {
            final Path textureDir = stagingDir.resolve(layout.textureDirectoryName());
            Files.createDirectories(textureDir);
            for (int i = 0; i < export.textures().size(); i++) {
                final CubismExportTexture tex = export.textures().get(i);
                final Path texPath = EditorMocExportBundleLayout.resolve(stagingDir, texturePaths.get(i));
                texturePages.add(ProtectedExportTexturePage.fromMemory(texPath, tex.width(), tex.height(), tex.argb()));
                written.add(texPath.toString());
            }
        }
        for (Map.Entry<String, String> entry : layout.companionJsonFiles(export).entrySet()) {
            final Path jsonPath = EditorMocExportBundleLayout.resolve(stagingDir, entry.getKey());
            Files.writeString(jsonPath, entry.getValue(), StandardCharsets.UTF_8);
            written.add(jsonPath.toString());
        }
        return new ProtectedExportSurfacePort.StagedMocBundle(List.copyOf(written), List.copyOf(texturePages));
    }

    static String modelStemFromMocFile(final File stagedMocFile) {
        return EditorMocExportBundleLayout.deriveBaseNameFromMocPath(stagedMocFile.toPath());
    }

    List<String> exportMocBundleProgrammatically(
            final Object modelSource,
            final Object modelInstance,
            final File stagedMocFile,
            final boolean includePhysics)
            throws IOException {
        Objects.requireNonNull(stagedMocFile, "stagedMocFile");
        final String stem = modelStemFromMocFile(stagedMocFile);
        final CubismMocExport export = exportMocInMemoryProgrammatically(
                modelSource, modelInstance, stem, stagedMocFile.getName(), includePhysics);
        final ProtectedExportSurfacePort.StagedMocBundle staged = stageInMemoryExport(export, stagedMocFile);
        ProtectedExportTextureEncoder.writeDirtyPages(staged.texturePages());
        return staged.stagedPaths();
    }

    // ------------------------------------------------------------------
    // Native file-cache force release
    // ------------------------------------------------------------------

    boolean releaseFileHandleFor(final File file) {
        Objects.requireNonNull(file, "file");
        final Object cache = handles.fileCacheInstance().readStatic();
        if (cache == null || !handles.fileCacheClass().isInstance(cache)) {
            return false;
        }
        final Object rawHandles = handles.fileCacheHandleList().invoke(cache);
        if (!(rawHandles instanceof List<?> list)) {
            return false;
        }
        for (Object handle : new ArrayList<>(list)) {
            if (handle == null || !handles.fileHandleClass().isInstance(handle)) {
                continue;
            }
            final Object handleFile = handles.fileHandleFile().invoke(handle);
            if (!(handleFile instanceof File path) || !path.equals(file)) {
                continue;
            }
            handles.fileHandleUnload().invoke(handle);
            handles.fileHandleRelease().invoke(handle, Boolean.TRUE);
            handles.fileCacheRemove().invoke(cache, handle);
        }
        final Object remaining = handles.fileCacheByFile().invoke(cache, file);
        return remaining == null;
    }

    List<String> fileHandleDiagnostics(final File file) {
        Objects.requireNonNull(file, "file");
        final Object cache = handles.fileCacheInstance().readStatic();
        final Object rawHandles =
                cache == null ? null : handles.fileCacheHandleList().invoke(cache);
        if (!(rawHandles instanceof List<?> list)) {
            return List.of();
        }
        final List<String> diagnostics = new ArrayList<>();
        for (Object handle : list) {
            if (handle == null || !handles.fileHandleClass().isInstance(handle)) {
                continue;
            }
            final Object handleFile = handles.fileHandleFile().invoke(handle);
            if (!(handleFile instanceof File path) || !path.equals(file)) {
                continue;
            }
            final Object loader = handles.fileHandleLoader().invoke(handle);
            final Object listeners = handles.fileHandleListeners().invoke(handle);
            diagnostics.add(handle.getClass().getName()
                    + "|loader=" + (loader == null ? "null" : loader.getClass().getName())
                    + "|listeners=" + (listeners instanceof List<?> l ? l.size() : "?"));
        }
        return List.copyOf(diagnostics);
    }
}
