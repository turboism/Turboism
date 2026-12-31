package dev.turboism.adapter.bytecode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static architecture guard enforcing that production bytecode transformers in {@code :runtime}
 * and {@code :bootstrap} never use {@link Class#forName}-based frame computation, never bypass
 * {@link AdapterBytecode} to instantiate ASM's default {@link org.objectweb.asm.ClassWriter},
 * and never introduce new {@code HostClassWriters} references beyond the frozen legacy baseline.
 */
final class FrameWriterNoClassForNameGuardTest {

    private static final String CANONICAL_FACTORY = "runtime/dev/turboism/adapter/bytecode/AdapterBytecode.java";
    private static final String LEGACY_FACADE =
            "runtime/dev/turboism/adapter/cubism/optimization/HostClassWriters.java";

    private static final Pattern NEW_CLASS_WRITER = Pattern.compile("\\bnew\\s+ClassWriter\\s*\\(");
    private static final Pattern EXTENDS_CLASS_WRITER = Pattern.compile("\\bextends\\s+ClassWriter\\b");
    private static final Pattern CLASS_FOR_NAME = Pattern.compile("\\bClass\\s*\\.\\s*forName\\s*\\(");
    private static final Pattern GET_COMMON_SUPER_CLASS = Pattern.compile("\\bgetCommonSuperClass\\s*\\([^)]*\\)");
    private static final Pattern CLASSLOADER_FRAME_MODE =
            Pattern.compile("\\bFrameWriterMode\\s*\\.\\s*CLASSLOADER\\b");
    private static final Pattern IMPLEMENTS_TRANSFORMER =
            Pattern.compile("\\bimplements\\b[^{]*\\bClassFileTransformer\\b");
    private static final Pattern REFERENCES_ADAPTER_BYTECODE = Pattern.compile("\\bAdapterBytecode\\b");
    private static final Pattern REFERENCES_HOST_CLASS_WRITERS = Pattern.compile("\\bHostClassWriters\\b");
    private static final Pattern USES_ASM = Pattern.compile("\\borg\\.objectweb\\.asm\\.");

    /**
     * Frozen baseline of legacy {@code HostClassWriters} callers retained for compatibility.
     * New code must call {@link AdapterBytecode} directly; entries may only be removed as callers
     * migrate off {@code HostClassWriters}.
     */
    private static final Set<String> LEGACY_HOST_CLASS_WRITERS_BASELINE = Set.of(
            "runtime/dev/turboism/adapter/cubism/archive/DocumentArchiveSaveTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/BufferedRandomAccessPatchScaffold.java",
            "runtime/dev/turboism/adapter/cubism/optimization/ReviewedMethodShape.java",
            "runtime/dev/turboism/adapter/cubism/optimization/atlas/cache/AtlasCacheReusePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/atlas/image/AtlasTileBboxPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/atlas/interactive/AtlasInteractiveRenderTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/baking/AnimationBakingTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/camera/CameraMatrixCacheBridge.java",
            "runtime/dev/turboism/adapter/cubism/optimization/camera/CameraMatrixCacheTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/clipmask/ClipMaskDeduplicationTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/clipmaskpicker/ClipMaskPickerTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/deferred/DeferredGlErrorCheckTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/drag/EditDragResponsivenessTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/export/ArchiveWriterPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/extendedinterpolation/ExtendedInterpolationSetupTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/extinterpsibling/ExtendedInterpolationSiblingTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/geometry/MatrixScratchBridge.java",
            "runtime/dev/turboism/adapter/cubism/optimization/geometry/MatrixScratchTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/geometry/WarpPositionProjectionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/glerror/GlGetErrorElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/hittest/MeshHitTestTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/image/ImageArchiveReuseTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/image/TextureUploadPreparationTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/inputpath/InputPathElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/inspector/InspectorPropertyBypassTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/interpolation/DerivedCacheSerializationPatch.java",
            "runtime/dev/turboism/adapter/cubism/optimization/lineupload/LineRendererUploadSplitTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/memory/MemoryLeakMitigationTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/meshedit/MeshEditAsmSupport.java",
            "runtime/dev/turboism/adapter/cubism/optimization/meshsetup/SkippedFrameMeshSetupElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelinstances/ModelInstanceCoalesceTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/ArchiveReadPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/DeserializeGcElisionPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/DeserializeReflectFastPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/DirectTextureUploadPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/DropCompletePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/ExtendedInterpolationParallelPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/ImageDecodePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/ModelOpenFlowPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/ModelVerifyAssertionPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/ParameterPaletteCoalescePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/PrimitiveArrayDeserializerPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/SaxBuilderFastPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelopen/StreamingXmlDeserializePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelupdate/ModelUpdateSkipTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/modelupdate/incremental/IncrementalUpdateTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/pair/ReinitPairElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/paramrow/ParameterRowRepaintTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/physicsopen/PhysicsOpenTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/psd/PsdAsmPatchSupport.java",
            "runtime/dev/turboism/adapter/cubism/optimization/psd/PsdLayerEncodePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/psd/PsdPassThroughBlendTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/psd/PsdRlePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/renderpass/RenderPassSceneInvalidationTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/renderpass/RenderPassTraversalBridge.java",
            "runtime/dev/turboism/adapter/cubism/optimization/renderpass/RenderPassTraversalTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/renderpass/RenderTextureColorPoolTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/save/PrimitiveArraySerializerPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/save/StreamingXmlArchivePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/save/UtImagePngPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/scenehandler/SceneHandlerCacheBridge.java",
            "runtime/dev/turboism/adapter/cubism/optimization/scenehandler/SceneHandlerCacheTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/serialization/FloatArrayParseTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/shader/ShaderUniformTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/sorting/MeshContainerLookupTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/sorting/SortingInfoCacheTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/stateelision/RedundantStateElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/triangulation/LazyTriangulationEdgePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/triangulation/NativeMeshEdgePatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/triangulation/TriangleListEdgeBuilderPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/triangulation/TriangulationAngleGuardPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/triangulation/TriangulationEdgeIndexPatcher.java",
            "runtime/dev/turboism/adapter/cubism/optimization/triangulation/TriangulationSpatialIndexTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/uniform/UniformLocationCallSiteTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/uniform/UniformLocationLifecycleTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/uploadelision/SkippedFrameUploadElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/warpdeform/EditSubtreeHostOpsEmitter.java",
            "runtime/dev/turboism/adapter/cubism/optimization/warpdeform/EditSubtreeOverlayAndKeyformEmitter.java",
            "runtime/dev/turboism/adapter/cubism/optimization/warpdeform/WarpDeformEditTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/warpdraw/WarpNormalPointElisionTransformer.java",
            "runtime/dev/turboism/adapter/cubism/optimization/warpgrid/WarpGridInterpolationTransformer.java");

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\r\\n]*");

    @Test
    void runtimeAndBootstrapProductionCodeNeverUsesClassForNameFrameComputation() throws IOException {
        final Path runtimeRoot = resolveSourceRoot("src/main/java", "runtime/src/main/java");
        final Path bootstrapRoot = resolveSourceRoot("../bootstrap/src/main/java", "bootstrap/src/main/java");

        assertTrue(Files.isDirectory(runtimeRoot), "Runtime source directory must exist: " + runtimeRoot);
        assertTrue(Files.isDirectory(bootstrapRoot), "Bootstrap source directory must exist: " + bootstrapRoot);

        final List<String> violations = new ArrayList<>();
        scanModule(runtimeRoot, "runtime", violations);
        scanModule(bootstrapRoot, "bootstrap", violations);

        assertTrue(
                violations.isEmpty(),
                "Load-time bytecode transformers must use AdapterBytecode's resource-based frame writers "
                        + "and must never invoke Class.forName during frame computation:\n  "
                        + String.join("\n  ", violations));
    }

    @Test
    void guardStablyFailsWhenClassForNameOrRawClassWriterIsIntroduced() {
        final List<String> factoryForName = findViolations(
                CANONICAL_FACTORY,
                "class AdapterBytecode { String commonSuperClass() { return Class.forName(\"a\").getName(); } }");
        assertFalse(factoryForName.isEmpty(), "AdapterBytecode calling Class.forName must fail the guard");

        final List<String> rawWriterInTransformer = findViolations(
                "runtime/dev/turboism/adapter/cubism/ExampleTransformer.java",
                "class ExampleTransformer { void run() { new ClassWriter(ClassWriter.COMPUTE_FRAMES); } }");
        assertFalse(
                rawWriterInTransformer.isEmpty(),
                "Direct new ClassWriter(...) outside AdapterBytecode must fail the guard");

        final List<String> bootstrapSubclass = findViolations(
                "bootstrap/dev/turboism/bootstrap/ExampleWriter.java",
                "class ExampleWriter extends ClassWriter { protected String getCommonSuperClass(String a, String b) { "
                        + "return Class.forName(a).getName(); } }");
        assertFalse(
                bootstrapSubclass.isEmpty(),
                "Extending ClassWriter or calling Class.forName in getCommonSuperClass must fail the guard");

        final List<String> legacyMode = findViolations(
                "runtime/dev/turboism/adapter/cubism/LegacyPatcher.java",
                "class LegacyPatcher { Object m = FrameWriterMode.CLASSLOADER; }");
        assertFalse(legacyMode.isEmpty(), "FrameWriterMode.CLASSLOADER reference must fail the guard");

        final List<String> transformerBypassingAdapterBytecode = findViolations(
                "runtime/dev/turboism/adapter/cubism/BypassTransformer.java",
                "import org.objectweb.asm.ClassVisitor;\n"
                        + "final class BypassTransformer implements ClassFileTransformer {}");
        assertFalse(
                transformerBypassingAdapterBytecode.isEmpty(),
                "ClassFileTransformer bypassing AdapterBytecode must fail the guard");

        final List<String> newHostClassWritersCaller = findViolations(
                "runtime/dev/turboism/adapter/cubism/NewCallerTransformer.java",
                "import dev.turboism.adapter.bytecode.AdapterBytecode;\n"
                        + "import dev.turboism.adapter.cubism.optimization.HostClassWriters;\n"
                        + "final class NewCallerTransformer implements ClassFileTransformer { "
                        + "void f(byte[] b) { AdapterBytecode.newClassReader(b); HostClassWriters.newClassReader(b); } }");
        assertFalse(
                newHostClassWritersCaller.isEmpty(),
                "New HostClassWriters reference outside the frozen baseline must fail the guard");
    }

    private static Path resolveSourceRoot(final String moduleRelative, final String repoRelative) {
        final Path modulePath = Paths.get(moduleRelative).toAbsolutePath().normalize();
        if (Files.isDirectory(modulePath)) {
            return modulePath;
        }
        return Paths.get(repoRelative).toAbsolutePath().normalize();
    }

    private static void scanModule(final Path sourceRoot, final String moduleLabel, final List<String> violations)
            throws IOException {
        final List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(sourceRoot)) {
            javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        for (final Path file : javaFiles) {
            final String rel =
                    moduleLabel + "/" + sourceRoot.relativize(file).toString().replace('\\', '/');
            final String source = Files.readString(file, StandardCharsets.UTF_8);
            violations.addAll(findViolations(rel, source));
        }
    }

    static List<String> findViolations(final String relPath, final String rawSource) {
        final String content = stripComments(rawSource);
        final List<String> hits = new ArrayList<>();

        if (CANONICAL_FACTORY.equals(relPath)) {
            collectMatches(
                    relPath,
                    content,
                    CLASS_FOR_NAME,
                    "AdapterBytecode must not call Class.forName during frame computation",
                    hits);
        } else {
            collectMatches(
                    relPath,
                    content,
                    NEW_CLASS_WRITER,
                    "must construct ClassWriter through AdapterBytecode instead of new ClassWriter(...)",
                    hits);
            collectMatches(
                    relPath,
                    content,
                    EXTENDS_CLASS_WRITER,
                    "must not subclass ClassWriter outside AdapterBytecode",
                    hits);
            if (GET_COMMON_SUPER_CLASS.matcher(content).find()) {
                collectMatches(
                        relPath,
                        content,
                        CLASS_FOR_NAME,
                        "must not call Class.forName in a file overriding getCommonSuperClass",
                        hits);
            }
            if (IMPLEMENTS_TRANSFORMER.matcher(content).find()
                    && (relPath.startsWith("runtime/")
                            || USES_ASM.matcher(content).find())
                    && !REFERENCES_ADAPTER_BYTECODE.matcher(content).find()) {
                hits.add(relPath + ":1 ClassFileTransformer must route bytecode handling through AdapterBytecode");
            }
            if (!LEGACY_FACADE.equals(relPath) && !LEGACY_HOST_CLASS_WRITERS_BASELINE.contains(relPath)) {
                collectMatches(
                        relPath,
                        content,
                        REFERENCES_HOST_CLASS_WRITERS,
                        "must call AdapterBytecode directly instead of deprecated HostClassWriters",
                        hits);
            }
        }

        collectMatches(
                relPath,
                content,
                CLASSLOADER_FRAME_MODE,
                "must not reference removed FrameWriterMode.CLASSLOADER",
                hits);

        return hits;
    }

    private static void collectMatches(
            final String relPath,
            final String content,
            final Pattern pattern,
            final String reason,
            final List<String> hits) {
        final Matcher matcher = pattern.matcher(content);
        while (matcher.find()) {
            final int line = countLines(content, matcher.start());
            hits.add(relPath + ":" + line + " " + reason);
        }
    }

    private static String stripComments(final String source) {
        final String withoutBlock = BLOCK_COMMENT.matcher(source).replaceAll(match -> {
            final String text = match.group();
            final StringBuilder newlines = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    newlines.append('\n');
                }
            }
            return newlines.toString();
        });
        return LINE_COMMENT.matcher(withoutBlock).replaceAll("");
    }

    private static int countLines(final String text, final int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
