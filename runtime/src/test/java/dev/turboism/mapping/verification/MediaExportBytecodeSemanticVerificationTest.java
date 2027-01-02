package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Static bytecode semantic verification across all 21 reviewed Cubism Editor JARs for the
 * headless PNG/video frame rendering pipeline, non-null default progress monitor factory,
 * and 19/20-argument animated GIF export parameter slot contracts.
 */
final class MediaExportBytecodeSemanticVerificationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String MEDIA_CONTRACTS_RESOURCE = "/dev/turboism/adapter/cubism/media-export-contracts.json";
    private static final String JOPTIONPANE_OWNER = "javax/swing/JOptionPane";
    private static final int TRANSPARENT_GIF_BG_RGB = 0x00FFFFFF;
    private static final String SCENE_ALL_SOUND_TRACKS_ALIAS = "cubism.editor-command.file.scene.all-sound-tracks";
    private static final String SOUND_TRACK_ALIAS = "cubism.editor-command.file.media.sound-track";
    private static final String SOUND_TRACK_ENTRY_TRACK_ALIAS =
            "cubism.editor-command.file.media.sound-track-entry.track";
    private static final String SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK_ALIAS =
            "cubism.editor-command.file.media.sound-track-entry.parent-scene-track";
    private static final String SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME_ALIAS =
            "cubism.editor-command.file.media.sound-track-entry.effective-start-frame";
    private static final String SOUND_TRACK_ENTRY_CLIPPED_START_FRAME_ALIAS =
            "cubism.editor-command.file.media.sound-track-entry.clipped-start-frame";
    private static final String SOUND_TRACK_ENTRY_CLIPPED_END_FRAME_ALIAS =
            "cubism.editor-command.file.media.sound-track-entry.clipped-end-frame";
    private static final String SOUND_EFFECT_ATTR_VOLUME_ALIAS =
            "cubism.editor-command.file.media.sound-effect.attr-volume";
    private static final String SOUND_TRACK_DEFAULT_VOLUME_ALIAS =
            "cubism.editor-command.file.media.sound-track.default-volume";
    private static final String ATTR_VOLUME_KEY_FRAMES_ALIAS =
            "cubism.editor-command.file.media.attr-volume.key-frames";
    private static final String APP_CTRL_IMPL_PREFIX = "com/live2d/cubism/appCtrlImpl/";
    private static final String PARENT_SCENE_TRACK_OWNER =
            "com/live2d/cubism/doc/animation/movie/track/CMvTrack_Scene_Source";
    private static final String ATTR_F_OWNER = "com/live2d/cubism/doc/animation/movie/effect/attr/CMvAttrF";
    private static final String ATTR_F_FIELD_DESC = "L" + ATTR_F_OWNER + ";";
    private static final String ATTR_F_RETURN_DESC = "()" + ATTR_F_FIELD_DESC;
    private static final String ATTR_VOLUME_FIELD_NAME = "attrVolume";
    private static final String VALUE_SEQUENCE_OWNER =
            "com/live2d/cubism/doc/animation/movie/effect/attr/value/ICValueSequence";
    private static final String CREATE_ALL_SOUND_TRACKS_METHOD = "createAllSoundTracks";
    private static final String LIST_RETURN_DESC = "()Ljava/util/List;";
    private static final String GET_START_FRAME_METHOD = "getStartFrame";
    private static final String GET_RESOURCE_DURATION_DEFAULT_METHOD = "getResourceDuration$default";
    private static final String INT_RETURN_DESC = "()I";
    private static final String GET_VALUE_DATA_METHOD = "getValueData";
    private static final String VALUE_SEQUENCE_RETURN_DESC = "()L" + VALUE_SEQUENCE_OWNER + ";";
    private static final String GET_KEY_FRAMES_METHOD = "getKeyFrames";
    private static final String INT_ARRAY_RETURN_DESC = "()[I";

    private static final Set<String> REQUIRED_MEDIA_ALIASES = Set.of(
            "cubism.editor-command.file.media.app-ctrl-instance",
            "cubism.editor-command.file.media.scene-width",
            "cubism.editor-command.file.media.scene-height",
            "cubism.editor-command.file.media.canvas-create",
            "cubism.editor-command.file.media.array-list-create",
            "cubism.editor-command.file.media.frame-time-create",
            "cubism.editor-command.file.media.frame-time-set",
            "cubism.editor-command.file.media.render-ctx-create",
            "cubism.editor-command.file.media.render-ctx-dispose",
            "cubism.editor-command.file.media.render-ctx-render-frame",
            "cubism.editor-command.file.media.writable-image.buffered-image",
            "cubism.editor-command.file.media.image-unpremultiply.instance",
            "cubism.editor-command.file.media.image-unpremultiply.apply",
            "cubism.editor-command.file.media.writable-image.write-image",
            "cubism.editor-command.file.media.progress-monitor.default",
            "cubism.editor-command.file.media.export-gif",
            "cubism.editor-command.file.scene.all-sound-tracks",
            "cubism.editor-command.file.media.sound-track-entry.track",
            "cubism.editor-command.file.media.sound-track-entry.parent-scene-track",
            "cubism.editor-command.file.media.sound-track-entry.effective-start-frame",
            "cubism.editor-command.file.media.sound-track-entry.clipped-start-frame",
            "cubism.editor-command.file.media.sound-track-entry.clipped-end-frame",
            "cubism.editor-command.file.media.sound-track.default-volume",
            "cubism.editor-command.file.media.sound-effect.attr-volume",
            "cubism.editor-command.file.media.attr-volume.double-value",
            "cubism.editor-command.file.media.attr-volume.key-frames");

    private record InsnEvent(int opcode, int intArg, String owner, String name, String desc, Object cst) {
        static InsnEvent plain(final int opcode) {
            return new InsnEvent(opcode, -1, null, null, null, null);
        }

        static InsnEvent withInt(final int opcode, final int arg) {
            return new InsnEvent(opcode, arg, null, null, null, null);
        }

        static InsnEvent type(final int opcode, final String type) {
            return new InsnEvent(opcode, -1, type, null, null, null);
        }

        static InsnEvent method(final int opcode, final String owner, final String name, final String desc) {
            return new InsnEvent(opcode, -1, owner, name, desc, null);
        }

        static InsnEvent ldc(final Object cst) {
            return new InsnEvent(Opcodes.LDC, -1, null, null, null, cst);
        }
    }

    private record ParsedClass(
            String superName,
            List<String> interfaces,
            Map<String, Integer> fieldAccessByKey,
            Map<String, Integer> methodAccessByKey,
            Map<String, String> methodSignatureByKey,
            Map<String, List<InsnEvent>> methodInsnsByKey) {}

    @Test
    void mediaExportContractsCoverAllReviewedCubismVersions() throws Exception {
        final List<String> reviewedVersions = loadReviewedVersions();
        assertTrue(!reviewedVersions.isEmpty(), "Expected reviewed Cubism releases");

        final JsonNode contractsRoot = loadMediaContracts();
        assertEquals(
                "turboism.media-export-contracts/v1",
                contractsRoot.path("format").asText(""));
        assertEquals(1, contractsRoot.path("schemaVersion").asInt(-1));

        for (final String version : reviewedVersions) {
            final JsonNode profile = findContractProfile(contractsRoot, version);
            assertNotNull(profile, "Missing media-export-contracts.json profile for Cubism " + version);
            final JsonNode renderCtx = profile.path("renderContext");
            final JsonNode gif = profile.path("gifExport");
            final boolean extraBool = gif.path("hasExtraBooleanArg").asBoolean();
            assertEquals(extraBool, renderCtx.path("hasExtraBooleanArg").asBoolean());
            assertEquals(extraBool ? 6 : 5, renderCtx.path("parameterCount").asInt(-1));
            assertEquals(0, renderCtx.path("sceneDocArgIndex").asInt(-1));
            assertEquals(1, renderCtx.path("widthArgIndex").asInt(-1));
            assertEquals(2, renderCtx.path("heightArgIndex").asInt(-1));
            assertEquals(
                    extraBool ? 3 : -1,
                    renderCtx.path("physicsMotionSyncArgIndex").asInt(-999));
            assertEquals(
                    extraBool ? 4 : -1,
                    renderCtx.path("physicsMotionSyncLocalSlot").asInt(-999));
            assertEquals(
                    extraBool ? 4 : 3,
                    renderCtx.path("showCanvasBackgroundArgIndex").asInt(-1));
            assertEquals(
                    extraBool ? 5 : 4,
                    renderCtx.path("showCanvasBackgroundLocalSlot").asInt(-1));
            assertTrue(renderCtx.path("invertTransparentBackground").asBoolean());
            assertEquals(
                    extraBool ? 5 : 4, renderCtx.path("showWatermarkArgIndex").asInt(-1));
            assertEquals(
                    extraBool ? 6 : 5, renderCtx.path("showWatermarkLocalSlot").asInt(-1));

            assertEquals(0, gif.path("appCtrlArgIndex").asInt(-1));
            assertEquals(1, gif.path("sceneDocArgIndex").asInt(-1));
            assertEquals(2, gif.path("startFrameArgIndex").asInt(-1));
            assertEquals(3, gif.path("endFrameArgIndex").asInt(-1));
            assertEquals(4, gif.path("canvasArgIndex").asInt(-1));
            assertEquals(5, gif.path("widthArgIndex").asInt(-1));
            assertEquals(6, gif.path("heightArgIndex").asInt(-1));
            assertEquals(7, gif.path("roundedFpsArgIndex").asInt(-1));
            assertEquals(8, gif.path("outputFileArgIndex").asInt(-1));
            assertEquals(9, gif.path("colorCountArgIndex").asInt(-1));
            assertEquals(10, gif.path("ditherArgIndex").asInt(-1));
            assertEquals(11, gif.path("loopCountArgIndex").asInt(-1));
            assertEquals(12, gif.path("supersamplingArgIndex").asInt(-1));
            assertEquals(13, gif.path("frameOptimizationArgIndex").asInt(-1));
            assertEquals(extraBool ? 20 : 19, gif.path("parameterCount").asInt(-1));
            assertEquals(
                    extraBool ? 14 : -1, gif.path("physicsMotionSyncArgIndex").asInt(-999));
            assertEquals(
                    extraBool ? 15 : 14,
                    gif.path("transparentBackgroundArgIndex").asInt(-1));
            assertEquals(
                    extraBool ? 15 : 14,
                    gif.path("transparentBackgroundLocalSlot").asInt(-1));
            assertEquals(extraBool ? 16 : 15, gif.path("fpsArgIndex").asInt(-1));
            assertEquals(
                    extraBool ? 17 : 16, gif.path("progressMonitorArgIndex").asInt(-1));
            assertEquals(
                    extraBool ? 18 : 17, gif.path("progressMonitorLocalSlot").asInt(-1));
            assertEquals(extraBool ? 18 : 17, gif.path("firstListArgIndex").asInt(-1));
            assertEquals(extraBool ? 19 : 18, gif.path("secondListArgIndex").asInt(-1));
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void allReviewedCubismJarsSatisfyMediaExportBytecodeSemantics() throws Exception {
        final Path refRoot = resolveCubismRefRoot();
        assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to run 21-JAR media export bytecode verification");

        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> reviewedVersions = loadReviewedVersions();
        final JsonNode contractsRoot = loadMediaContracts();
        final List<String> failures = new ArrayList<>();

        for (final String version : reviewedVersions) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jarPath)) {
                failures.add(version + ": missing host JAR " + jarPath);
                continue;
            }
            final Path recordPath = projectRoot.resolve(
                    "build/generated/verification/cubism-" + version + "-editor-file-commands.json");
            if (!Files.isRegularFile(recordPath)) {
                failures.add(version + ": missing materialized verification record " + recordPath);
                continue;
            }

            final Map<String, JsonNode> selectorsByAlias = loadSelectorsByAlias(recordPath);
            final JsonNode profile = findContractProfile(contractsRoot, version);
            if (profile == null) {
                failures.add(version + ": missing media-export-contracts.json profile");
                continue;
            }

            final Map<String, ParsedClass> classCache = new LinkedHashMap<>();
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                // 1. Verify every required media selector exists with exact flags in the JAR.
                for (final String alias : REQUIRED_MEDIA_ALIASES) {
                    final JsonNode sel = selectorsByAlias.get(alias);
                    if (sel == null) {
                        failures.add(version + ": missing selector alias " + alias + " in verification record");
                        continue;
                    }
                    verifySelectorInJar(version, jar, classCache, sel, failures);
                }

                // 2. Verify low-level PNG render & write pipeline has ZERO JOptionPane calls.
                for (final String alias : List.of(
                        "cubism.editor-command.file.media.render-ctx-render-frame",
                        "cubism.editor-command.file.media.writable-image.buffered-image",
                        "cubism.editor-command.file.media.image-unpremultiply.apply",
                        "cubism.editor-command.file.media.writable-image.write-image")) {
                    final JsonNode sel = selectorsByAlias.get(alias);
                    if (sel != null) {
                        verifyNoJOptionPaneCalls(version, jar, classCache, sel, failures);
                    }
                }

                // 3. Verify non-null default progress monitor factory exists.
                final JsonNode progressSel =
                        selectorsByAlias.get("cubism.editor-command.file.media.progress-monitor.default");
                if (progressSel != null) {
                    verifyNonNullFactoryMethod(version, jar, classCache, progressSel, failures);
                }

                // 4. Verify GIF export bytecode parameter semantics match media-export-contracts.json.
                final JsonNode gifSel = selectorsByAlias.get("cubism.editor-command.file.media.export-gif");
                if (gifSel != null && progressSel != null) {
                    verifyGifExportBytecodeSemantics(
                            version, jar, classCache, gifSel, progressSel, profile.path("gifExport"), failures);
                }

                // 4b. Verify renderContext constructor boolean slots and host GIF caller inversion polarity.
                final JsonNode renderCtxSel =
                        selectorsByAlias.get("cubism.editor-command.file.media.render-ctx-create");
                if (renderCtxSel != null && gifSel != null) {
                    verifyRenderContextBytecodeSemantics(
                            version,
                            jar,
                            classCache,
                            renderCtxSel,
                            gifSel,
                            profile.path("renderContext"),
                            profile.path("gifExport"),
                            failures);
                }

                // 5. Verify nested sound track entry & volume key-frame bytecode body semantics.
                verifyAudioTrackAndVolumeBytecodeSemantics(version, jar, classCache, selectorsByAlias, failures);
            }
        }

        assertTrue(
                failures.isEmpty(),
                "Media export bytecode semantic verification failed (" + failures.size() + " issue(s)):\n  - "
                        + String.join("\n  - ", failures));
    }

    @Test
    @ReviewedCubismArtifactTest
    void allReviewedCubismJarsSatisfyBatchExportHostBytecodeContracts() throws Exception {
        final List<String> reviewedVersions = loadReviewedVersions();
        assertTrue(!reviewedVersions.isEmpty(), "Expected reviewed Cubism releases");

        final GeneratedCallSiteBundleRegistry.BundleDescriptor batchBundle =
                GeneratedCallSiteBundleRegistry.all().stream()
                        .filter(bundle -> "command-batch-export.json".equals(bundle.resourceName())
                                && "GeneratedBatchSceneExportCallSites".equals(bundle.className()))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError(
                                        "Missing GeneratedBatchSceneExportCallSites descriptor in GeneratedCallSiteBundleRegistry"));

        final Map<String, GeneratedCallSiteBundleRegistry.EntryDescriptor> entriesByName = new LinkedHashMap<>();
        for (final GeneratedCallSiteBundleRegistry.EntryDescriptor entry : batchBundle.entries()) {
            assertFalse(
                    entry.optional(),
                    "Batch export call-site entry must be required: " + entry.name() + " (" + entry.alias() + ")");
            assertEquals(
                    GeneratedCallSiteBundleRegistry.HandleKind.METHOD,
                    entry.kind(),
                    "Batch export call-site entry must be an instance method: " + entry.name());
            entriesByName.put(entry.name(), entry);
        }
        final List<String> expectedEntryNames = List.of(
                "animationContentSceneDocs",
                "sceneDocSceneSource",
                "sceneSourceIsExportMotionFile",
                "sceneSourceSceneName",
                "sceneSourceGuid",
                "guidValue");
        assertEquals(
                Set.copyOf(expectedEntryNames),
                entriesByName.keySet(),
                "Unexpected entry set in command-batch-export.json");

        final Path refRoot = resolveCubismRefRoot();
        assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to run 21-JAR batch export bytecode verification");

        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> failures = new ArrayList<>();
        final Map<String, String> baselineOwnerAndDescByAlias = new LinkedHashMap<>();

        for (final String version : reviewedVersions) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jarPath)) {
                failures.add(version + ": missing host JAR " + jarPath);
                continue;
            }
            final Path recordPath = projectRoot.resolve(
                    "build/generated/verification/cubism-" + version + "-editor-file-commands.json");
            if (!Files.isRegularFile(recordPath)) {
                failures.add(version + ": missing materialized verification record " + recordPath);
                continue;
            }
            final Map<String, JsonNode> selectorsByAlias = loadSelectorsByAlias(recordPath);
            final Map<String, ParsedClass> classCache = new LinkedHashMap<>();

            try (JarFile jar = new JarFile(jarPath.toFile())) {
                final Map<String, JsonNode> resolvedByEntry = new LinkedHashMap<>();
                for (final GeneratedCallSiteBundleRegistry.EntryDescriptor entry : batchBundle.entries()) {
                    final JsonNode sel = selectorsByAlias.get(entry.alias());
                    if (sel == null) {
                        failures.add(version + ": missing batch selector alias " + entry.alias());
                        continue;
                    }
                    verifySelectorInJar(version, jar, classCache, sel, failures);
                    resolvedByEntry.put(entry.name(), sel);

                    final String owner = sel.path("ownerInternalName").asText("");
                    final String memberName = sel.path("memberName").asText("");
                    final String descriptor = sel.path("descriptor").asText("");
                    final ParsedClass parsed = readParsedClass(jar, classCache, owner);
                    if (parsed != null) {
                        final Integer access = parsed.methodAccessByKey().get(memberName + ":" + descriptor);
                        if (access != null) {
                            if ((access & Opcodes.ACC_PUBLIC) == 0) {
                                failures.add(version + " [" + entry.alias() + "]: expected public method on " + owner);
                            }
                            if ((access & Opcodes.ACC_STATIC) != 0) {
                                failures.add(
                                        version + " [" + entry.alias() + "]: expected instance method on " + owner);
                            }
                        }
                    }

                    final String ownerAndDesc = owner + " " + descriptor;
                    final String baseline = baselineOwnerAndDescByAlias.putIfAbsent(entry.alias(), ownerAndDesc);
                    if (baseline != null && !baseline.equals(ownerAndDesc)) {
                        failures.add(version + " [" + entry.alias()
                                + "]: owner/descriptor drifted across versions (baseline=" + baseline + ", actual="
                                + ownerAndDesc + ")");
                    }
                }

                verifyBatchSceneEnumerationChainSemantics(version, jar, classCache, resolvedByEntry, failures);
            }
        }

        assertTrue(
                failures.isEmpty(),
                "Batch export host bytecode verification failed (" + failures.size() + " issue(s)):\n  - "
                        + String.join("\n  - ", failures));
    }

    private static void verifyBatchSceneEnumerationChainSemantics(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final Map<String, JsonNode> resolvedByEntry,
            final List<String> failures)
            throws IOException {
        final JsonNode sceneDocsSel = resolvedByEntry.get("animationContentSceneDocs");
        final JsonNode sceneSourceSel = resolvedByEntry.get("sceneDocSceneSource");
        final JsonNode isExportSel = resolvedByEntry.get("sceneSourceIsExportMotionFile");
        final JsonNode sceneNameSel = resolvedByEntry.get("sceneSourceSceneName");
        final JsonNode guidSel = resolvedByEntry.get("sceneSourceGuid");
        final JsonNode guidValueSel = resolvedByEntry.get("guidValue");
        if (sceneDocsSel == null
                || sceneSourceSel == null
                || isExportSel == null
                || sceneNameSel == null
                || guidSel == null
                || guidValueSel == null) {
            return;
        }

        final String sceneDocsDesc = sceneDocsSel.path("descriptor").asText("");
        if (!sceneDocsDesc.startsWith("()L") || !sceneDocsDesc.endsWith(";")) {
            failures.add(version + " [animationContentSceneDocs]: expected zero-arg reference return descriptor, got "
                    + sceneDocsDesc);
        }

        final String sceneSourceOwner = isExportSel.path("ownerInternalName").asText("");
        if (!sceneSourceOwner.equals(sceneNameSel.path("ownerInternalName").asText(""))
                || !sceneSourceOwner.equals(guidSel.path("ownerInternalName").asText(""))) {
            failures.add(version + ": scene-source aliases must share one ownerInternalName (isExport="
                    + sceneSourceOwner + ", sceneName="
                    + sceneNameSel.path("ownerInternalName").asText("") + ", guid="
                    + guidSel.path("ownerInternalName").asText("") + ")");
        }

        final String expectedSceneSourceDesc = "()L" + sceneSourceOwner + ";";
        final String actualSceneSourceDesc = sceneSourceSel.path("descriptor").asText("");
        if (!expectedSceneSourceDesc.equals(actualSceneSourceDesc)) {
            failures.add(version + " [sceneDocSceneSource]: expected descriptor " + expectedSceneSourceDesc + ", got "
                    + actualSceneSourceDesc);
        }

        final String isExportDesc = isExportSel.path("descriptor").asText("");
        if (!"()Z".equals(isExportDesc)) {
            failures.add(version + " [sceneSourceIsExportMotionFile]: expected ()Z, got " + isExportDesc);
        }

        final String sceneNameDesc = sceneNameSel.path("descriptor").asText("");
        if (!"()Ljava/lang/String;".equals(sceneNameDesc)) {
            failures.add(version + " [sceneSourceSceneName]: expected ()Ljava/lang/String;, got " + sceneNameDesc);
        }

        final String guidOwner = guidValueSel.path("ownerInternalName").asText("");
        final String actualGuidDesc = guidSel.path("descriptor").asText("");
        if (!actualGuidDesc.startsWith("()L") || !actualGuidDesc.endsWith(";")) {
            failures.add(version + " [sceneSourceGuid]: expected zero-arg reference return descriptor, got "
                    + actualGuidDesc);
        } else {
            final String guidReturnOwner = actualGuidDesc.substring(3, actualGuidDesc.length() - 1);
            if (!isAssignableTo(jar, classCache, guidReturnOwner, guidOwner)) {
                failures.add(version + " [sceneSourceGuid]: return type " + guidReturnOwner
                        + " is not assignable to guidValue owner " + guidOwner);
            }
        }

        final String guidValueDesc = guidValueSel.path("descriptor").asText("");
        if (!"()Ljava/lang/String;".equals(guidValueDesc)) {
            failures.add(version + " [guidValue]: expected ()Ljava/lang/String;, got " + guidValueDesc);
        }
    }

    private static boolean isAssignableTo(
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final String candidateInternalName,
            final String targetInternalName)
            throws IOException {
        if (candidateInternalName == null || candidateInternalName.isEmpty()) {
            return false;
        }
        if (candidateInternalName.equals(targetInternalName)) {
            return true;
        }
        final ParsedClass parsed = readParsedClass(jar, classCache, candidateInternalName);
        if (parsed == null) {
            return false;
        }
        if (parsed.superName() != null && isAssignableTo(jar, classCache, parsed.superName(), targetInternalName)) {
            return true;
        }
        for (final String iface : parsed.interfaces()) {
            if (isAssignableTo(jar, classCache, iface, targetInternalName)) {
                return true;
            }
        }
        return false;
    }

    private static void verifySelectorInJar(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final JsonNode sel,
            final List<String> failures)
            throws IOException {
        final String alias = sel.path("alias").asText();
        final String kind = sel.path("kind").asText();
        final String owner = sel.path("ownerInternalName").asText();
        final String memberName = sel.path("memberName").asText("");
        final String descriptor = sel.path("descriptor").asText("");
        final int requiredFlags = sel.path("requiredAccessFlags").asInt(0);
        final int forbiddenFlags = sel.path("forbiddenAccessFlags").asInt(0);

        final ParsedClass parsed = readParsedClass(jar, classCache, owner);
        if (parsed == null) {
            failures.add(version + " [" + alias + "]: missing class " + owner);
            return;
        }
        final String key = memberName + ":" + descriptor;
        if ("field".equals(kind)) {
            final Integer access = parsed.fieldAccessByKey().get(key);
            if (access == null) {
                failures.add(
                        version + " [" + alias + "]: missing field " + owner + "." + memberName + ":" + descriptor);
                return;
            }
            if ((access & requiredFlags) != requiredFlags || (access & forbiddenFlags) != 0) {
                failures.add(version + " [" + alias + "]: field access flags mismatch (actual=" + access + ")");
            }
        } else {
            final Integer access = parsed.methodAccessByKey().get(key);
            if (access == null) {
                failures.add(version + " [" + alias + "]: missing method " + owner + "." + memberName + descriptor);
                return;
            }
            if ((access & requiredFlags) != requiredFlags || (access & forbiddenFlags) != 0) {
                failures.add(version + " [" + alias + "]: method access flags mismatch (actual=" + access + ")");
            }
        }
    }

    private static void verifyNoJOptionPaneCalls(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final JsonNode sel,
            final List<String> failures)
            throws IOException {
        final String owner = sel.path("ownerInternalName").asText();
        final String memberName = sel.path("memberName").asText();
        final String descriptor = sel.path("descriptor").asText();
        final ParsedClass parsed = readParsedClass(jar, classCache, owner);
        if (parsed == null) return;
        final List<InsnEvent> insns = parsed.methodInsnsByKey().get(memberName + ":" + descriptor);
        if (insns == null) return;

        for (int i = 0; i < insns.size(); i++) {
            final InsnEvent insn = insns.get(i);
            if (JOPTIONPANE_OWNER.equals(insn.owner()) && insn.name() != null) {
                failures.add(version + ": forbidden JOptionPane call " + insn.owner() + "." + insn.name() + insn.desc()
                        + " in " + owner + "." + memberName + descriptor + " at insn#" + i);
            }
        }
    }

    private static void verifyNonNullFactoryMethod(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final JsonNode sel,
            final List<String> failures)
            throws IOException {
        final String owner = sel.path("ownerInternalName").asText();
        final String memberName = sel.path("memberName").asText();
        final String descriptor = sel.path("descriptor").asText();
        final ParsedClass parsed = readParsedClass(jar, classCache, owner);
        if (parsed == null) return;
        final List<InsnEvent> insns = parsed.methodInsnsByKey().get(memberName + ":" + descriptor);
        if (insns == null) return;

        boolean hasAReturn = false;
        boolean returnsNullDirectly = false;
        for (int i = 0; i < insns.size(); i++) {
            if (insns.get(i).opcode() == Opcodes.ARETURN) {
                hasAReturn = true;
                if (i > 0 && insns.get(i - 1).opcode() == Opcodes.ACONST_NULL) {
                    returnsNullDirectly = true;
                }
            }
        }
        if (!hasAReturn || returnsNullDirectly) {
            failures.add(version + ": progress monitor factory " + owner + "." + memberName + descriptor
                    + " does not return a non-null instance");
        }
    }

    private static void verifyGifExportBytecodeSemantics(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final JsonNode gifSel,
            final JsonNode progressSel,
            final JsonNode gifContract,
            final List<String> failures)
            throws IOException {
        final String owner = gifSel.path("ownerInternalName").asText();
        final String bridgeName = gifSel.path("memberName").asText();
        final String bridgeDesc = gifSel.path("descriptor").asText();
        final ParsedClass parsed = readParsedClass(jar, classCache, owner);
        if (parsed == null) return;
        final List<InsnEvent> bridgeInsns = parsed.methodInsnsByKey().get(bridgeName + ":" + bridgeDesc);
        if (bridgeInsns == null) return;

        InsnEvent targetCall = null;
        for (final InsnEvent insn : bridgeInsns) {
            if (owner.equals(insn.owner()) && insn.desc() != null && insn.desc().endsWith(")Z")) {
                targetCall = insn;
                break;
            }
        }
        if (targetCall == null) {
            failures.add(version + ": GIF static bridge " + owner + "." + bridgeName + bridgeDesc
                    + " did not delegate to an implementation method");
            return;
        }
        final List<InsnEvent> ops = parsed.methodInsnsByKey().get(targetCall.name() + ":" + targetCall.desc());
        if (ops == null) {
            failures.add(version + ": missing GIF implementation method " + owner + "." + targetCall.name()
                    + targetCall.desc());
            return;
        }

        // Check 1: frame count = iload endFrame - iload startFrame + 1.
        final int startFrameSlot = gifContract.path("startFrameArgIndex").asInt(-1);
        final int endFrameSlot = gifContract.path("endFrameArgIndex").asInt(-1);
        boolean foundFrameCount = false;
        for (int i = 0; i + 4 < ops.size(); i++) {
            if (isVarOp(ops.get(i), Opcodes.ILOAD, endFrameSlot)
                    && isVarOp(ops.get(i + 1), Opcodes.ILOAD, startFrameSlot)
                    && ops.get(i + 2).opcode() == Opcodes.ISUB
                    && ops.get(i + 3).opcode() == Opcodes.ICONST_1
                    && ops.get(i + 4).opcode() == Opcodes.IADD) {
                foundFrameCount = true;
                break;
            }
        }
        if (!foundFrameCount) {
            failures.add(version + ": GIF impl missing frame-range arithmetic (iload " + endFrameSlot + " - iload "
                    + startFrameSlot + " + 1)");
        }

        // Check 2: width and height copied to locals and passed to new BufferedImage(w, h, 2).
        final int widthSlot = gifContract.path("widthArgIndex").asInt(-1);
        final int heightSlot = gifContract.path("heightArgIndex").asInt(-1);
        int widthCopyLocal = -1;
        int heightCopyLocal = -1;
        for (int i = 0; i + 1 < ops.size(); i++) {
            if (isVarOp(ops.get(i), Opcodes.ILOAD, widthSlot) && ops.get(i + 1).opcode() == Opcodes.ISTORE) {
                widthCopyLocal = ops.get(i + 1).intArg();
            }
            if (isVarOp(ops.get(i), Opcodes.ILOAD, heightSlot) && ops.get(i + 1).opcode() == Opcodes.ISTORE) {
                heightCopyLocal = ops.get(i + 1).intArg();
            }
        }
        boolean foundBufferedImage = false;
        for (int i = 0; i + 5 < ops.size(); i++) {
            final InsnEvent newInsn = ops.get(i);
            final InsnEvent initCall = ops.get(i + 5);
            if (newInsn.opcode() == Opcodes.NEW
                    && "java/awt/image/BufferedImage".equals(newInsn.owner())
                    && ops.get(i + 1).opcode() == Opcodes.DUP
                    && (isVarOp(ops.get(i + 2), Opcodes.ILOAD, widthSlot)
                            || (widthCopyLocal >= 0 && isVarOp(ops.get(i + 2), Opcodes.ILOAD, widthCopyLocal)))
                    && (isVarOp(ops.get(i + 3), Opcodes.ILOAD, heightSlot)
                            || (heightCopyLocal >= 0 && isVarOp(ops.get(i + 3), Opcodes.ILOAD, heightCopyLocal)))
                    && isIntConst(ops.get(i + 4), 2)
                    && "java/awt/image/BufferedImage".equals(initCall.owner())
                    && "<init>".equals(initCall.name())
                    && "(III)V".equals(initCall.desc())) {
                foundBufferedImage = true;
                break;
            }
        }
        if (!foundBufferedImage) {
            failures.add(version + ": GIF impl missing BufferedImage(iload " + widthSlot + ", iload " + heightSlot
                    + ", 2) allocation");
        }

        // Check 3: transparentBackground slot (iload 14 or iload 15) copied to local and gates 0x00FFFFFF bg color.
        final int expectedTransparentSlot =
                gifContract.path("transparentBackgroundLocalSlot").asInt(-1);
        int transparentCopyLocal = -1;
        for (int i = 0; i + 1 < ops.size(); i++) {
            if (isVarOp(ops.get(i), Opcodes.ILOAD, expectedTransparentSlot)
                    && ops.get(i + 1).opcode() == Opcodes.ISTORE) {
                transparentCopyLocal = ops.get(i + 1).intArg();
                break;
            }
        }
        boolean foundTransparentBranch = false;
        if (transparentCopyLocal >= 0) {
            for (int i = 0; i + 2 < ops.size(); i++) {
                if (isVarOp(ops.get(i), Opcodes.ILOAD, transparentCopyLocal)
                        && ops.get(i + 1).opcode() == Opcodes.IFEQ
                        && ops.get(i + 2).opcode() == Opcodes.LDC
                        && Integer.valueOf(TRANSPARENT_GIF_BG_RGB)
                                .equals(ops.get(i + 2).cst())) {
                    foundTransparentBranch = true;
                    break;
                }
            }
        }
        if (!foundTransparentBranch) {
            failures.add(version + ": GIF impl transparentBackground local slot " + expectedTransparentSlot
                    + " did not guard transparent background branch (0x00FFFFFF)");
        }

        // Check 4: progress monitor slot passed to a helper in the progress monitor's parent package
        // whose descriptor takes and returns the verified progress monitor type from the selector record.
        final int expectedProgressSlot =
                gifContract.path("progressMonitorLocalSlot").asInt(-1);
        final String progressMonitorOwner =
                progressSel.path("ownerInternalName").asText("");
        final String expectedProgressTypeDesc = "L" + progressMonitorOwner + ";";
        final String expectedProgressWrapperDesc = "(" + expectedProgressTypeDesc + ")" + expectedProgressTypeDesc;
        final String expectedOwnerPrefix = parentPackagePrefix(progressMonitorOwner);
        boolean foundProgressMonitor = false;
        for (int i = 0; i + 1 < ops.size(); i++) {
            final InsnEvent call = ops.get(i + 1);
            if (isVarOp(ops.get(i), Opcodes.ALOAD, expectedProgressSlot)
                    && call.owner() != null
                    && !expectedOwnerPrefix.isEmpty()
                    && call.owner().startsWith(expectedOwnerPrefix)
                    && expectedProgressWrapperDesc.equals(call.desc())) {
                foundProgressMonitor = true;
                break;
            }
        }
        if (!foundProgressMonitor) {
            failures.add(version + ": GIF impl missing progress monitor load at aload " + expectedProgressSlot);
        }

        // Check 5: colorCountArgIndex (slot 9) passed to jp/noids/graphics/a/a/d.a([BufferedImage;IZ)L...d;
        final int colorCountSlot = gifContract.path("colorCountArgIndex").asInt(-1);
        boolean foundColorCountCall = false;
        for (int i = 0; i + 2 < ops.size(); i++) {
            final InsnEvent call = ops.get(i + 2);
            if (isVarOp(ops.get(i), Opcodes.ILOAD, colorCountSlot)
                    && ops.get(i + 1).opcode() == Opcodes.ICONST_1
                    && call.opcode() == Opcodes.INVOKESTATIC
                    && "jp/noids/graphics/a/a/d".equals(call.owner())
                    && "a".equals(call.name())
                    && "([Ljava/awt/image/BufferedImage;IZ)Ljp/noids/graphics/a/a/d;".equals(call.desc())) {
                foundColorCountCall = true;
                break;
            }
        }
        if (!foundColorCountCall) {
            failures.add(version + ": GIF impl colorCount slot (iload " + colorCountSlot
                    + ") did not feed jp/noids/graphics/a/a/d.a");
        }

        // Check 6: ditherArgIndex (slot 10) passed to GIF encoding task constructor taking (..., d, Z, D, Z, b)V
        final int ditherSlot = gifContract.path("ditherArgIndex").asInt(-1);
        boolean foundDitherCall = false;
        for (int i = 0; i + 4 < ops.size(); i++) {
            final InsnEvent call = ops.get(i + 4);
            if (isVarOp(ops.get(i), Opcodes.ILOAD, ditherSlot)
                    && ops.get(i + 1).opcode() == Opcodes.DLOAD
                    && ops.get(i + 2).opcode() == Opcodes.ILOAD
                    && ops.get(i + 3).opcode() == Opcodes.ALOAD
                    && call.opcode() == Opcodes.INVOKESPECIAL
                    && "<init>".equals(call.name())
                    && call.desc() != null
                    && call.desc().endsWith("Ljp/noids/graphics/a/a/d;ZDZLjp/noids/graphics/d/b;)V")) {
                foundDitherCall = true;
                break;
            }
        }
        if (!foundDitherCall) {
            failures.add(version + ": GIF impl dither slot (iload " + ditherSlot
                    + ") did not feed GIF encoding task constructor");
        }

        // Check 7: loopCountArgIndex (slot 11) passed to jp/noids/graphics/d/b.<init>(Object, d, I)V
        final int loopCountSlot = gifContract.path("loopCountArgIndex").asInt(-1);
        boolean foundLoopCountCall = false;
        for (int i = 0; i + 1 < ops.size(); i++) {
            final InsnEvent call = ops.get(i + 1);
            if (isVarOp(ops.get(i), Opcodes.ILOAD, loopCountSlot)
                    && call.opcode() == Opcodes.INVOKESPECIAL
                    && "jp/noids/graphics/d/b".equals(call.owner())
                    && "<init>".equals(call.name())
                    && "(Ljava/lang/Object;Ljp/noids/graphics/a/a/d;I)V".equals(call.desc())) {
                foundLoopCountCall = true;
                break;
            }
        }
        if (!foundLoopCountCall) {
            failures.add(version + ": GIF impl loopCount slot (iload " + loopCountSlot
                    + ") did not feed jp/noids/graphics/d/b.<init>");
        }

        // Check 8: supersamplingArgIndex (slot 12) gates width * 2 and height * 2 (imul 2)
        final int supersamplingSlot = gifContract.path("supersamplingArgIndex").asInt(-1);
        boolean foundWidthSupersampling = false;
        boolean foundHeightSupersampling = false;
        for (int i = 0; i + 4 < ops.size(); i++) {
            if (isVarOp(ops.get(i), Opcodes.ILOAD, supersamplingSlot)
                    && ops.get(i + 1).opcode() == Opcodes.IFEQ
                    && ops.get(i + 3).opcode() == Opcodes.ICONST_2
                    && ops.get(i + 4).opcode() == Opcodes.IMUL) {
                if (isVarOp(ops.get(i + 2), Opcodes.ILOAD, widthSlot)) {
                    foundWidthSupersampling = true;
                } else if (isVarOp(ops.get(i + 2), Opcodes.ILOAD, heightSlot)) {
                    foundHeightSupersampling = true;
                }
            }
        }
        if (!foundWidthSupersampling || !foundHeightSupersampling) {
            failures.add(version + ": GIF impl supersampling slot (iload " + supersamplingSlot
                    + ") did not gate width/height imul 2 branches (width=" + foundWidthSupersampling + ", height="
                    + foundHeightSupersampling + ")");
        }

        // Check 9: frameOptimizationArgIndex (slot 13) passed to frame rendering/optimization task constructor
        final int frameOptSlot = gifContract.path("frameOptimizationArgIndex").asInt(-1);
        final String renderCtxOwner = owner + "$a";
        final String expectedRenderCtxSuffix = "L" + renderCtxOwner + ";)V";
        boolean foundFrameOptCall = false;
        for (int i = 0; i < ops.size(); i++) {
            if (!isVarOp(ops.get(i), Opcodes.ILOAD, frameOptSlot)) {
                continue;
            }
            for (int j = i + 1; j < ops.size() && j <= i + 20; j++) {
                final InsnEvent call = ops.get(j);
                if (call.opcode() == Opcodes.INVOKESPECIAL
                        && "<init>".equals(call.name())
                        && call.desc() != null
                        && call.desc().contains(";ILjava/lang/String;ZLkotlin/jvm/internal/Ref$ObjectRef;")
                        && call.desc().endsWith(expectedRenderCtxSuffix)) {
                    foundFrameOptCall = true;
                    break;
                }
            }
            if (foundFrameOptCall) {
                break;
            }
        }
        if (!foundFrameOptCall) {
            failures.add(version + ": GIF impl frameOptimization slot (iload " + frameOptSlot
                    + ") did not feed frame optimization task constructor");
        }

        // Check 10: physicsMotionSyncArgIndex (slot 14 on 5.2+) passed to com/live2d/cubism/appCtrlImpl/a$a.<init>
        final boolean hasExtraBooleanArg =
                gifContract.path("hasExtraBooleanArg").asBoolean();
        final int physicsSlot = gifContract.path("physicsMotionSyncArgIndex").asInt(-1);
        if (hasExtraBooleanArg) {
            boolean foundPhysicsCall = false;
            for (int i = 0; i < ops.size(); i++) {
                if (!isVarOp(ops.get(i), Opcodes.ILOAD, physicsSlot)) {
                    continue;
                }
                for (int j = i + 1; j < ops.size() && j <= i + 12; j++) {
                    final InsnEvent call = ops.get(j);
                    if (call.opcode() == Opcodes.INVOKESPECIAL
                            && renderCtxOwner.equals(call.owner())
                            && "<init>".equals(call.name())
                            && call.desc() != null
                            && call.desc().startsWith("(Lcom/live2d/cubism/doc/animation/CSceneDocument;IIZZZI")) {
                        foundPhysicsCall = true;
                        break;
                    }
                }
                if (foundPhysicsCall) {
                    break;
                }
            }
            if (!foundPhysicsCall) {
                failures.add(version + ": GIF impl physicsMotionSync slot (iload " + physicsSlot + ") did not feed "
                        + renderCtxOwner + ".<init>");
            }
        } else {
            if (physicsSlot != -1) {
                failures.add(version + ": expected physicsMotionSyncArgIndex=-1 on 19-arg version, got " + physicsSlot);
            }
            final boolean found19ArgRenderCtxInit = ops.stream()
                    .anyMatch(e -> e.opcode() == Opcodes.INVOKESPECIAL
                            && renderCtxOwner.equals(e.owner())
                            && "<init>".equals(e.name())
                            && e.desc() != null
                            && e.desc().startsWith("(Lcom/live2d/cubism/doc/animation/CSceneDocument;IIZZI"));
            if (!found19ArgRenderCtxInit) {
                failures.add(version + ": GIF impl missing 19-arg " + renderCtxOwner + ".<init>(...IIZZI...)");
            }
        }
    }

    private static void verifyRenderContextBytecodeSemantics(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final JsonNode renderCtxSel,
            final JsonNode gifSel,
            final JsonNode renderCtxContract,
            final JsonNode gifContract,
            final List<String> failures)
            throws IOException {
        final String renderCtxOwner = renderCtxSel.path("ownerInternalName").asText("");
        final String memberName = renderCtxSel.path("memberName").asText("");
        final String descriptor = renderCtxSel.path("descriptor").asText("");
        final boolean hasExtraBooleanArg =
                renderCtxContract.path("hasExtraBooleanArg").asBoolean();
        final String expectedDescriptor = hasExtraBooleanArg
                ? "(Lcom/live2d/cubism/doc/animation/CSceneDocument;IIZZZ)V"
                : "(Lcom/live2d/cubism/doc/animation/CSceneDocument;IIZZ)V";
        if (!expectedDescriptor.equals(descriptor)) {
            failures.add(version + ": renderContext descriptor mismatch (expected=" + expectedDescriptor + ", actual="
                    + descriptor + ")");
        }

        final ParsedClass renderCtxClass = readParsedClass(jar, classCache, renderCtxOwner);
        if (renderCtxClass == null) {
            return;
        }
        final List<InsnEvent> ops = renderCtxClass.methodInsnsByKey().get(memberName + ":" + descriptor);
        if (ops == null) {
            failures.add(
                    version + ": missing renderContext bytecode " + renderCtxOwner + "." + memberName + descriptor);
            return;
        }

        // Check 1: showCanvasBackgroundLocalSlot flows directly to GEntity.setEnabled(Z)V.
        final int bgLocalSlot =
                renderCtxContract.path("showCanvasBackgroundLocalSlot").asInt(-1);
        boolean foundBgSetEnabled = false;
        for (int i = 0; i + 1 < ops.size(); i++) {
            final InsnEvent call = ops.get(i + 1);
            if (isVarOp(ops.get(i), Opcodes.ILOAD, bgLocalSlot)
                    && call.opcode() == Opcodes.INVOKEVIRTUAL
                    && "com/live2d/graphics3d/entity/GEntity".equals(call.owner())
                    && "setEnabled".equals(call.name())
                    && "(Z)V".equals(call.desc())) {
                foundBgSetEnabled = true;
                break;
            }
        }
        if (!foundBgSetEnabled) {
            failures.add(version + ": renderContext showCanvasBackgroundLocalSlot (iload " + bgLocalSlot
                    + ") did not feed GEntity.setEnabled(Z)V");
        }

        // Check 2: showWatermarkLocalSlot guards Live2D_logo.png watermark loading.
        final int watermarkLocalSlot =
                renderCtxContract.path("showWatermarkLocalSlot").asInt(-1);
        boolean foundWatermarkGuard = false;
        for (int i = 0; i + 1 < ops.size(); i++) {
            if (!isVarOp(ops.get(i), Opcodes.ILOAD, watermarkLocalSlot)
                    || ops.get(i + 1).opcode() != Opcodes.IFEQ) {
                continue;
            }
            for (int j = i + 2; j < ops.size() && j <= i + 12; j++) {
                final InsnEvent insn = ops.get(j);
                if (insn.opcode() == Opcodes.LDC
                        && insn.cst() instanceof String text
                        && text.contains("Live2D_logo.png")) {
                    foundWatermarkGuard = true;
                    break;
                }
            }
            if (foundWatermarkGuard) {
                break;
            }
        }
        if (!foundWatermarkGuard) {
            failures.add(version + ": renderContext showWatermarkLocalSlot (iload " + watermarkLocalSlot
                    + ") did not guard Live2D_logo.png");
        }

        // Check 3: 5.2+ physicsMotionSyncLocalSlot is ANDed with ParamCtrlBakeUtils.d/f(CSceneSource)Z and stored.
        final int physicsLocalSlot =
                renderCtxContract.path("physicsMotionSyncLocalSlot").asInt(-1);
        if (hasExtraBooleanArg) {
            boolean foundPhysicsAndStore = false;
            for (int i = 0; i < ops.size(); i++) {
                if (!isVarOp(ops.get(i), Opcodes.ILOAD, physicsLocalSlot)) {
                    continue;
                }
                for (int j = i + 1; j + 2 < ops.size() && j <= i + 10; j++) {
                    final InsnEvent call = ops.get(j);
                    if (call.opcode() == Opcodes.INVOKEVIRTUAL
                            && "com/live2d/cubism/doc/animation/paramCtrl/ParamCtrlBakeUtils".equals(call.owner())
                            && ("d".equals(call.name()) || "f".equals(call.name()))
                            && "(Lcom/live2d/cubism/doc/animation/CSceneSource;)Z".equals(call.desc())
                            && ops.get(j + 1).opcode() == Opcodes.IAND
                            && ops.get(j + 2).opcode() == Opcodes.PUTFIELD
                            && renderCtxOwner.equals(ops.get(j + 2).owner())
                            && "Z".equals(ops.get(j + 2).desc())) {
                        foundPhysicsAndStore = true;
                        break;
                    }
                }
                if (foundPhysicsAndStore) {
                    break;
                }
            }
            if (!foundPhysicsAndStore) {
                failures.add(version + ": renderContext physicsMotionSyncLocalSlot (iload " + physicsLocalSlot
                        + ") did not iand with ParamCtrlBakeUtils.d/f(CSceneSource)Z and write boolean field");
            }
        } else {
            final boolean callsBakeUtils = ops.stream()
                    .anyMatch(e -> "com/live2d/cubism/doc/animation/paramCtrl/ParamCtrlBakeUtils".equals(e.owner()));
            if (callsBakeUtils) {
                failures.add(version + ": unexpected ParamCtrlBakeUtils call in 5-arg renderContext constructor");
            }
        }

        // Check 4: host GIF caller negates transparentBackground before passing it to renderContext.<init>.
        final String gifOwner = gifSel.path("ownerInternalName").asText("");
        final String bridgeName = gifSel.path("memberName").asText("");
        final String bridgeDesc = gifSel.path("descriptor").asText("");
        final ParsedClass gifClass = readParsedClass(jar, classCache, gifOwner);
        if (gifClass == null) {
            return;
        }
        final List<InsnEvent> bridgeInsns = gifClass.methodInsnsByKey().get(bridgeName + ":" + bridgeDesc);
        if (bridgeInsns == null) {
            return;
        }
        InsnEvent gifImplCall = null;
        for (final InsnEvent insn : bridgeInsns) {
            if (gifOwner.equals(insn.owner())
                    && insn.desc() != null
                    && insn.desc().endsWith(")Z")) {
                gifImplCall = insn;
                break;
            }
        }
        if (gifImplCall == null) {
            return;
        }
        final List<InsnEvent> gifOps = gifClass.methodInsnsByKey().get(gifImplCall.name() + ":" + gifImplCall.desc());
        if (gifOps == null) {
            return;
        }
        final int gifTransparentLocal =
                gifContract.path("transparentBackgroundLocalSlot").asInt(-1);
        final boolean expectInverted =
                renderCtxContract.path("invertTransparentBackground").asBoolean();
        boolean foundInvertedCallerArg = false;
        for (int i = 0; i + 5 < gifOps.size(); i++) {
            if (isVarOp(gifOps.get(i), Opcodes.ILOAD, gifTransparentLocal)
                    && gifOps.get(i + 1).opcode() == Opcodes.IFNE
                    && gifOps.get(i + 2).opcode() == Opcodes.ICONST_1
                    && gifOps.get(i + 3).opcode() == Opcodes.GOTO
                    && gifOps.get(i + 4).opcode() == Opcodes.ICONST_0) {
                for (int j = i + 5; j < gifOps.size() && j <= i + 12; j++) {
                    final InsnEvent initCall = gifOps.get(j);
                    if (initCall.opcode() == Opcodes.INVOKESPECIAL
                            && renderCtxOwner.equals(initCall.owner())
                            && "<init>".equals(initCall.name())) {
                        foundInvertedCallerArg = true;
                        break;
                    }
                }
            }
            if (foundInvertedCallerArg) {
                break;
            }
        }
        if (expectInverted != foundInvertedCallerArg) {
            failures.add(version + ": host GIF caller transparentBackground inversion polarity mismatch "
                    + "(contract invertTransparentBackground=" + expectInverted + ", bytecodeInverted="
                    + foundInvertedCallerArg + ")");
        }
    }

    private static void verifyAudioTrackAndVolumeBytecodeSemantics(
            final String version,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final Map<String, JsonNode> selectorsByAlias,
            final List<String> failures)
            throws IOException {
        final JsonNode allSoundTracksSel = selectorsByAlias.get(SCENE_ALL_SOUND_TRACKS_ALIAS);
        final JsonNode soundTrackSel = selectorsByAlias.get(SOUND_TRACK_ALIAS);
        final JsonNode entryTrackSel = selectorsByAlias.get(SOUND_TRACK_ENTRY_TRACK_ALIAS);
        final JsonNode entryParentSel = selectorsByAlias.get(SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK_ALIAS);
        final JsonNode entryStartFrameSel = selectorsByAlias.get(SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME_ALIAS);
        final JsonNode entryClippedStartSel = selectorsByAlias.get(SOUND_TRACK_ENTRY_CLIPPED_START_FRAME_ALIAS);
        final JsonNode entryClippedEndSel = selectorsByAlias.get(SOUND_TRACK_ENTRY_CLIPPED_END_FRAME_ALIAS);
        final JsonNode soundDefaultVolumeSel = selectorsByAlias.get(SOUND_TRACK_DEFAULT_VOLUME_ALIAS);
        final JsonNode soundEffectAttrVolumeSel = selectorsByAlias.get(SOUND_EFFECT_ATTR_VOLUME_ALIAS);
        final JsonNode attrKeyFramesSel = selectorsByAlias.get(ATTR_VOLUME_KEY_FRAMES_ALIAS);
        if (allSoundTracksSel == null
                || soundTrackSel == null
                || entryTrackSel == null
                || entryParentSel == null
                || entryStartFrameSel == null
                || entryClippedStartSel == null
                || entryClippedEndSel == null
                || soundDefaultVolumeSel == null
                || soundEffectAttrVolumeSel == null
                || attrKeyFramesSel == null) {
            return;
        }

        final String soundTrackOwner = soundTrackSel.path("ownerInternalName").asText("");
        final String soundTrackFieldDesc = "L" + soundTrackOwner + ";";
        final String parentSceneTrackFieldDesc = "L" + PARENT_SCENE_TRACK_OWNER + ";";

        final String entryOwner = entryTrackSel.path("ownerInternalName").asText("");
        if (!entryOwner.equals(entryParentSel.path("ownerInternalName").asText(""))
                || !entryOwner.equals(
                        entryStartFrameSel.path("ownerInternalName").asText(""))
                || !entryOwner.equals(
                        entryClippedStartSel.path("ownerInternalName").asText(""))
                || !entryOwner.equals(
                        entryClippedEndSel.path("ownerInternalName").asText(""))) {
            failures.add(version + ": sound-track-entry aliases must share a single ownerInternalName (track="
                    + entryOwner + ", parent="
                    + entryParentSel.path("ownerInternalName").asText("")
                    + ", startFrame="
                    + entryStartFrameSel.path("ownerInternalName").asText("")
                    + ", clippedStart="
                    + entryClippedStartSel.path("ownerInternalName").asText("")
                    + ", clippedEnd="
                    + entryClippedEndSel.path("ownerInternalName").asText("") + ")");
            return;
        }

        // 5a. Verify CSceneSource.getAllSoundTracks() generic return type and factory instantiation of entryOwner.
        final String sceneOwner = allSoundTracksSel.path("ownerInternalName").asText("");
        final String allSoundTracksKey = allSoundTracksSel.path("memberName").asText("") + ":"
                + allSoundTracksSel.path("descriptor").asText("");
        final ParsedClass sceneClass = readParsedClass(jar, classCache, sceneOwner);
        if (sceneClass != null) {
            final String expectedGenericSig = "()Ljava/util/List<L" + entryOwner + ";>;";
            final String actualSig = sceneClass.methodSignatureByKey().get(allSoundTracksKey);
            if (!expectedGenericSig.equals(actualSig)) {
                failures.add(version + ": " + sceneOwner + "." + allSoundTracksKey + " generic signature mismatch "
                        + "(expected=" + expectedGenericSig + ", actual=" + actualSig + ")");
            }
            final List<InsnEvent> allSoundTracksInsns =
                    sceneClass.methodInsnsByKey().get(allSoundTracksKey);
            final boolean delegatesToCreate = allSoundTracksInsns != null
                    && allSoundTracksInsns.stream()
                            .anyMatch(e -> sceneOwner.equals(e.owner())
                                    && CREATE_ALL_SOUND_TRACKS_METHOD.equals(e.name())
                                    && LIST_RETURN_DESC.equals(e.desc()));
            if (!delegatesToCreate) {
                failures.add(version + ": " + sceneOwner + "." + allSoundTracksKey + " did not delegate to "
                        + CREATE_ALL_SOUND_TRACKS_METHOD + LIST_RETURN_DESC);
            }
            final List<InsnEvent> createInsns =
                    sceneClass.methodInsnsByKey().get(CREATE_ALL_SOUND_TRACKS_METHOD + ":" + LIST_RETURN_DESC);
            final String expectedEntryInitDesc = "(" + soundTrackFieldDesc + parentSceneTrackFieldDesc + ")V";
            final boolean instantiatesEntry = createInsns != null
                    && createInsns.stream().anyMatch(e -> e.opcode() == Opcodes.NEW && entryOwner.equals(e.owner()))
                    && createInsns.stream()
                            .anyMatch(e -> e.opcode() == Opcodes.INVOKESPECIAL
                                    && entryOwner.equals(e.owner())
                                    && "<init>".equals(e.name())
                                    && expectedEntryInitDesc.equals(e.desc()));
            if (!instantiatesEntry) {
                failures.add(version + ": " + sceneOwner + "." + CREATE_ALL_SOUND_TRACKS_METHOD
                        + " does not instantiate " + entryOwner + ".<init>" + expectedEntryInitDesc);
            }
        }

        // 5b. Verify entry.track() is a direct instance-field getter returning CMvTrack_JavaSoundTrack_Source.
        final ParsedClass entryClass = readParsedClass(jar, classCache, entryOwner);
        if (entryClass != null) {
            final String trackFieldName = verifyDirectInstanceGetter(
                    version, entryClass, entryOwner, entryTrackSel, soundTrackFieldDesc, Opcodes.ARETURN, failures);
            // 5c. Verify entry.parent-scene-track() is a direct instance-field getter returning CMvTrack_Scene_Source.
            final String parentFieldName = verifyDirectInstanceGetter(
                    version,
                    entryClass,
                    entryOwner,
                    entryParentSel,
                    parentSceneTrackFieldDesc,
                    Opcodes.ARETURN,
                    failures);

            // 5d. Verify entry.effective-start-frame() computes track.getStartFrame() + parent.getStartFrame().
            final String startMethodName = entryStartFrameSel.path("memberName").asText("");
            final String startMethodDesc = entryStartFrameSel.path("descriptor").asText("");
            if (!INT_RETURN_DESC.equals(startMethodDesc)) {
                failures.add(version + " [" + SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME_ALIAS + "]: expected descriptor "
                        + INT_RETURN_DESC + ", got " + startMethodDesc);
            }
            final List<InsnEvent> startInsns =
                    entryClass.methodInsnsByKey().get(startMethodName + ":" + startMethodDesc);
            if (startInsns == null) {
                failures.add(version + " [" + SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME_ALIAS + "]: missing bytecode");
            } else {
                final boolean readsTrackField = trackFieldName != null
                        && startInsns.stream()
                                .anyMatch(e -> e.opcode() == Opcodes.GETFIELD
                                        && entryOwner.equals(e.owner())
                                        && trackFieldName.equals(e.name())
                                        && soundTrackFieldDesc.equals(e.desc()));
                final boolean readsParentField = parentFieldName != null
                        && startInsns.stream()
                                .anyMatch(e -> e.opcode() == Opcodes.GETFIELD
                                        && entryOwner.equals(e.owner())
                                        && parentFieldName.equals(e.name())
                                        && parentSceneTrackFieldDesc.equals(e.desc()));
                final boolean callsSoundTrackStart = startInsns.stream()
                        .anyMatch(e -> soundTrackOwner.equals(e.owner())
                                && GET_START_FRAME_METHOD.equals(e.name())
                                && INT_RETURN_DESC.equals(e.desc()));
                final boolean callsParentSceneStart = startInsns.stream()
                        .anyMatch(e -> PARENT_SCENE_TRACK_OWNER.equals(e.owner())
                                && GET_START_FRAME_METHOD.equals(e.name())
                                && INT_RETURN_DESC.equals(e.desc()));
                final boolean addsAndReturnsInt = startInsns.stream().anyMatch(e -> e.opcode() == Opcodes.IADD)
                        && !startInsns.isEmpty()
                        && startInsns.get(startInsns.size() - 1).opcode() == Opcodes.IRETURN;
                if (!readsTrackField
                        || !readsParentField
                        || !callsSoundTrackStart
                        || !callsParentSceneStart
                        || !addsAndReturnsInt) {
                    failures.add(version + " [" + SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME_ALIAS + "]: " + entryOwner
                            + "." + startMethodName + startMethodDesc
                            + " did not match effective start frame semantics (readsTrack=" + readsTrackField
                            + ", readsParent=" + readsParentField + ", callsTrackStart=" + callsSoundTrackStart
                            + ", callsParentStart=" + callsParentSceneStart + ", addsInt=" + addsAndReturnsInt + ")");
                }
            }

            // 5d-bis. Verify entry.clipped-start-frame() computes max(effectiveStartFrame(), boundStart()).
            final String clippedStartName =
                    entryClippedStartSel.path("memberName").asText("");
            final String clippedStartDesc =
                    entryClippedStartSel.path("descriptor").asText("");
            if (!INT_RETURN_DESC.equals(clippedStartDesc)) {
                failures.add(version + " [" + SOUND_TRACK_ENTRY_CLIPPED_START_FRAME_ALIAS + "]: expected descriptor "
                        + INT_RETURN_DESC + ", got " + clippedStartDesc);
            }
            final List<InsnEvent> clippedStartInsns =
                    entryClass.methodInsnsByKey().get(clippedStartName + ":" + clippedStartDesc);
            if (clippedStartInsns == null) {
                failures.add(version + " [" + SOUND_TRACK_ENTRY_CLIPPED_START_FRAME_ALIAS + "]: missing bytecode");
            } else {
                final List<String> selfIntCalls = clippedStartInsns.stream()
                        .filter(e -> e.opcode() == Opcodes.INVOKEVIRTUAL
                                && entryOwner.equals(e.owner())
                                && INT_RETURN_DESC.equals(e.desc()))
                        .map(InsnEvent::name)
                        .distinct()
                        .toList();
                final boolean callsEffectiveStart = selfIntCalls.contains(startMethodName);
                final boolean hasMaxBranch = clippedStartInsns.stream().anyMatch(e -> e.opcode() == Opcodes.IF_ICMPLE);
                final boolean returnsInt = !clippedStartInsns.isEmpty()
                        && clippedStartInsns.get(clippedStartInsns.size() - 1).opcode() == Opcodes.IRETURN;
                if (!callsEffectiveStart || selfIntCalls.size() < 2 || !hasMaxBranch || !returnsInt) {
                    failures.add(version + " [" + SOUND_TRACK_ENTRY_CLIPPED_START_FRAME_ALIAS + "]: " + entryOwner
                            + "." + clippedStartName + clippedStartDesc
                            + " did not match max(effectiveStart, boundStart) semantics (calls=" + selfIntCalls
                            + ", hasMaxBranch=" + hasMaxBranch + ", returnsInt=" + returnsInt + ")");
                }
            }

            // 5d-ter. Verify entry.clipped-end-frame() computes min(unclippedEnd(), boundEnd()).
            final String clippedEndName = entryClippedEndSel.path("memberName").asText("");
            final String clippedEndDesc = entryClippedEndSel.path("descriptor").asText("");
            if (!INT_RETURN_DESC.equals(clippedEndDesc)) {
                failures.add(version + " [" + SOUND_TRACK_ENTRY_CLIPPED_END_FRAME_ALIAS + "]: expected descriptor "
                        + INT_RETURN_DESC + ", got " + clippedEndDesc);
            }
            final List<InsnEvent> clippedEndInsns =
                    entryClass.methodInsnsByKey().get(clippedEndName + ":" + clippedEndDesc);
            if (clippedEndInsns == null) {
                failures.add(version + " [" + SOUND_TRACK_ENTRY_CLIPPED_END_FRAME_ALIAS + "]: missing bytecode");
            } else {
                final List<String> selfIntCalls = clippedEndInsns.stream()
                        .filter(e -> e.opcode() == Opcodes.INVOKEVIRTUAL
                                && entryOwner.equals(e.owner())
                                && INT_RETURN_DESC.equals(e.desc()))
                        .map(InsnEvent::name)
                        .distinct()
                        .toList();
                final boolean callsUnclippedEnd = selfIntCalls.stream().anyMatch(m -> {
                    final List<InsnEvent> calleeInsns =
                            entryClass.methodInsnsByKey().get(m + ":" + INT_RETURN_DESC);
                    if (calleeInsns == null) {
                        return false;
                    }
                    final boolean callsStart = calleeInsns.stream()
                            .anyMatch(e -> e.opcode() == Opcodes.INVOKEVIRTUAL
                                    && entryOwner.equals(e.owner())
                                    && startMethodName.equals(e.name())
                                    && INT_RETURN_DESC.equals(e.desc()));
                    final boolean callsResourceDuration = calleeInsns.stream()
                            .anyMatch(e -> soundTrackOwner.equals(e.owner())
                                    && GET_RESOURCE_DURATION_DEFAULT_METHOD.equals(e.name()));
                    final boolean subtractsOneForInclusiveEnd =
                            calleeInsns.stream().anyMatch(e -> e.opcode() == Opcodes.ICONST_1)
                                    && calleeInsns.stream().anyMatch(e -> e.opcode() == Opcodes.ISUB);
                    return callsStart && callsResourceDuration && subtractsOneForInclusiveEnd;
                });
                final boolean hasMinBranch = clippedEndInsns.stream().anyMatch(e -> e.opcode() == Opcodes.IF_ICMPGE);
                final boolean returnsInt = !clippedEndInsns.isEmpty()
                        && clippedEndInsns.get(clippedEndInsns.size() - 1).opcode() == Opcodes.IRETURN;
                if (selfIntCalls.size() < 2 || !callsUnclippedEnd || !hasMinBranch || !returnsInt) {
                    failures.add(version + " [" + SOUND_TRACK_ENTRY_CLIPPED_END_FRAME_ALIAS + "]: " + entryOwner
                            + "." + clippedEndName + clippedEndDesc
                            + " did not match min(unclippedEnd, boundEnd) semantics (calls=" + selfIntCalls
                            + ", callsUnclippedEnd=" + callsUnclippedEnd
                            + ", hasMinBranch=" + hasMinBranch + ", returnsInt=" + returnsInt + ")");
                }
            }
        }

        // 5e. Verify CMvEffect_SoundDefault.getAttrVolume$cubism() reads attrVolume and returns CMvAttrF.
        final String soundEffectOwner =
                soundEffectAttrVolumeSel.path("ownerInternalName").asText("");
        final String soundEffectMethodName =
                soundEffectAttrVolumeSel.path("memberName").asText("");
        final String soundEffectMethodDesc =
                soundEffectAttrVolumeSel.path("descriptor").asText("");
        if (!ATTR_F_RETURN_DESC.equals(soundEffectMethodDesc)) {
            failures.add(version + " [" + SOUND_EFFECT_ATTR_VOLUME_ALIAS + "]: expected descriptor "
                    + ATTR_F_RETURN_DESC + ", got " + soundEffectMethodDesc);
        }
        final ParsedClass soundEffectClass = readParsedClass(jar, classCache, soundEffectOwner);
        if (soundEffectClass != null) {
            final List<InsnEvent> attrVolumeInsns =
                    soundEffectClass.methodInsnsByKey().get(soundEffectMethodName + ":" + soundEffectMethodDesc);
            final boolean readsAttrVolumeField = attrVolumeInsns != null
                    && attrVolumeInsns.stream()
                            .anyMatch(e -> e.opcode() == Opcodes.GETFIELD
                                    && soundEffectOwner.equals(e.owner())
                                    && ATTR_VOLUME_FIELD_NAME.equals(e.name())
                                    && ATTR_F_FIELD_DESC.equals(e.desc()));
            final boolean returnsAttrVolume =
                    attrVolumeInsns != null && attrVolumeInsns.stream().anyMatch(e -> e.opcode() == Opcodes.ARETURN);
            if (!readsAttrVolumeField || !returnsAttrVolume) {
                failures.add(version + " [" + SOUND_EFFECT_ATTR_VOLUME_ALIAS + "]: " + soundEffectOwner + "."
                        + soundEffectMethodName + soundEffectMethodDesc
                        + " did not read field " + ATTR_VOLUME_FIELD_NAME + " of type " + ATTR_F_FIELD_DESC);
            }
        }

        // 5e. Verify CMvAttrF.getKeyFrames()[I delegates via getValueData() to ICValueSequence.getKeyFrames()[I.
        final String attrOwner = attrKeyFramesSel.path("ownerInternalName").asText("");
        final String attrMethodName = attrKeyFramesSel.path("memberName").asText("");
        final String attrMethodDesc = attrKeyFramesSel.path("descriptor").asText("");
        final ParsedClass attrClass = readParsedClass(jar, classCache, attrOwner);
        if (attrClass != null) {
            final List<InsnEvent> keyFrameInsns =
                    attrClass.methodInsnsByKey().get(attrMethodName + ":" + attrMethodDesc);
            final boolean callsGetValueData = keyFrameInsns != null
                    && keyFrameInsns.stream()
                            .anyMatch(e -> attrOwner.equals(e.owner())
                                    && GET_VALUE_DATA_METHOD.equals(e.name())
                                    && VALUE_SEQUENCE_RETURN_DESC.equals(e.desc()));
            final boolean callsSeqKeyFrames = keyFrameInsns != null
                    && keyFrameInsns.stream()
                            .anyMatch(e -> VALUE_SEQUENCE_OWNER.equals(e.owner())
                                    && GET_KEY_FRAMES_METHOD.equals(e.name())
                                    && INT_ARRAY_RETURN_DESC.equals(e.desc()));
            final boolean returnsArray = keyFrameInsns != null
                    && !keyFrameInsns.isEmpty()
                    && keyFrameInsns.get(keyFrameInsns.size() - 1).opcode() == Opcodes.ARETURN;
            if (!callsGetValueData || !callsSeqKeyFrames || !returnsArray) {
                failures.add(version + " [" + ATTR_VOLUME_KEY_FRAMES_ALIAS + "]: " + attrOwner + "." + attrMethodName
                        + attrMethodDesc + " did not delegate via getValueData() to ICValueSequence.getKeyFrames()[I");
            }
        }

        // 5f. Verify native Cubism export path under com/live2d/cubism/appCtrlImpl/ reads
        // CMvEffect_SoundDefault.getAttrVolume$cubism() for sound-track entries and NEVER invokes
        // CMvTrack_JavaSoundTrack_Source.getDefaultVolume().
        final String defaultVolumeOwner =
                soundDefaultVolumeSel.path("ownerInternalName").asText("");
        final String defaultVolumeName =
                soundDefaultVolumeSel.path("memberName").asText("");
        final String defaultVolumeDesc =
                soundDefaultVolumeSel.path("descriptor").asText("");
        final List<String> nativeAttrVolumeExportMethods = new ArrayList<>();
        final List<String> nativeDefaultVolumeCallers = new ArrayList<>();
        final var jarEntries = jar.entries();
        while (jarEntries.hasMoreElements()) {
            final JarEntry je = jarEntries.nextElement();
            final String jeName = je.getName();
            if (!jeName.startsWith(APP_CTRL_IMPL_PREFIX) || !jeName.endsWith(".class")) {
                continue;
            }
            final String internalName = jeName.substring(0, jeName.length() - ".class".length());
            final ParsedClass parsed = readParsedClass(jar, classCache, internalName);
            if (parsed == null) {
                continue;
            }
            for (final Map.Entry<String, List<InsnEvent>> methodEntry :
                    parsed.methodInsnsByKey().entrySet()) {
                final List<InsnEvent> insns = methodEntry.getValue();
                boolean callsAttrVolume = false;
                boolean touchesSoundTrackEntry = false;
                boolean callsDefaultVolume = false;
                for (final InsnEvent e : insns) {
                    if (soundEffectOwner.equals(e.owner())
                            && soundEffectMethodName.equals(e.name())
                            && soundEffectMethodDesc.equals(e.desc())) {
                        callsAttrVolume = true;
                    }
                    if (entryOwner.equals(e.owner())) {
                        touchesSoundTrackEntry = true;
                    }
                    if (defaultVolumeOwner.equals(e.owner())
                            && defaultVolumeName.equals(e.name())
                            && defaultVolumeDesc.equals(e.desc())) {
                        callsDefaultVolume = true;
                    }
                }
                if (callsAttrVolume && touchesSoundTrackEntry) {
                    nativeAttrVolumeExportMethods.add(internalName + "." + methodEntry.getKey());
                }
                if (callsDefaultVolume) {
                    nativeDefaultVolumeCallers.add(internalName + "." + methodEntry.getKey());
                }
            }
        }
        if (nativeAttrVolumeExportMethods.isEmpty()) {
            failures.add(version + ": expected at least one native export method under " + APP_CTRL_IMPL_PREFIX
                    + " invoking " + soundEffectOwner + "." + soundEffectMethodName + soundEffectMethodDesc
                    + " on sound track entries (" + entryOwner + ")");
        }
        if (!nativeDefaultVolumeCallers.isEmpty()) {
            failures.add(version + ": unexpected native export call(s) to " + defaultVolumeOwner + "."
                    + defaultVolumeName + defaultVolumeDesc + " under " + APP_CTRL_IMPL_PREFIX + ": "
                    + nativeDefaultVolumeCallers);
        }
    }

    private static String verifyDirectInstanceGetter(
            final String version,
            final ParsedClass parsedClass,
            final String owner,
            final JsonNode sel,
            final String expectedFieldDesc,
            final int expectedReturnOpcode,
            final List<String> failures) {
        final String alias = sel.path("alias").asText("");
        final String methodName = sel.path("memberName").asText("");
        final String methodDesc = sel.path("descriptor").asText("");
        final String expectedMethodDesc = "()" + expectedFieldDesc;
        if (!expectedMethodDesc.equals(methodDesc)) {
            failures.add(
                    version + " [" + alias + "]: expected descriptor " + expectedMethodDesc + ", got " + methodDesc);
            return null;
        }
        final List<InsnEvent> insns = parsedClass.methodInsnsByKey().get(methodName + ":" + methodDesc);
        if (insns == null
                || insns.size() != 3
                || !isVarOp(insns.get(0), Opcodes.ALOAD, 0)
                || insns.get(1).opcode() != Opcodes.GETFIELD
                || !owner.equals(insns.get(1).owner())
                || !expectedFieldDesc.equals(insns.get(1).desc())
                || insns.get(2).opcode() != expectedReturnOpcode) {
            failures.add(version + " [" + alias + "]: " + owner + "." + methodName + methodDesc
                    + " is not a direct instance-field getter for " + expectedFieldDesc);
            return null;
        }
        return insns.get(1).name();
    }

    private static String parentPackagePrefix(final String internalName) {
        final int lastSlash = internalName.lastIndexOf('/');
        if (lastSlash <= 0) {
            return "";
        }
        final int parentSlash = internalName.lastIndexOf('/', lastSlash - 1);
        return parentSlash > 0 ? internalName.substring(0, parentSlash + 1) : internalName.substring(0, lastSlash + 1);
    }

    private static boolean isVarOp(final InsnEvent insn, final int opcode, final int varIndex) {
        return insn.opcode() == opcode && insn.intArg() == varIndex;
    }

    private static boolean isIntConst(final InsnEvent insn, final int expected) {
        if (expected == 2 && insn.opcode() == Opcodes.ICONST_2) {
            return true;
        }
        return (insn.opcode() == Opcodes.BIPUSH || insn.opcode() == Opcodes.SIPUSH) && insn.intArg() == expected;
    }

    private static ParsedClass readParsedClass(
            final JarFile jar, final Map<String, ParsedClass> cache, final String internalName) throws IOException {
        if (cache.containsKey(internalName)) {
            return cache.get(internalName);
        }
        final JarEntry entry = jar.getJarEntry(internalName + ".class");
        if (entry == null) {
            cache.put(internalName, null);
            return null;
        }
        final String[] superHolder = new String[1];
        final List<String> interfaces = new ArrayList<>();
        final Map<String, Integer> fieldAccess = new LinkedHashMap<>();
        final Map<String, Integer> methodAccess = new LinkedHashMap<>();
        final Map<String, String> methodSignature = new LinkedHashMap<>();
        final Map<String, List<InsnEvent>> methodInsns = new LinkedHashMap<>();
        try (InputStream in = jar.getInputStream(entry)) {
            new ClassReader(in)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(
                                        final int version,
                                        final int access,
                                        final String name,
                                        final String signature,
                                        final String superName,
                                        final String[] ifaces) {
                                    superHolder[0] = superName;
                                    if (ifaces != null) {
                                        for (final String iface : ifaces) {
                                            interfaces.add(iface);
                                        }
                                    }
                                }

                                @Override
                                public FieldVisitor visitField(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final Object value) {
                                    fieldAccess.put(name + ":" + descriptor, access);
                                    return null;
                                }

                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    final String key = name + ":" + descriptor;
                                    methodAccess.put(key, access);
                                    if (signature != null) {
                                        methodSignature.put(key, signature);
                                    }
                                    final List<InsnEvent> events = new ArrayList<>();
                                    methodInsns.put(key, events);
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitInsn(final int opcode) {
                                            events.add(InsnEvent.plain(opcode));
                                        }

                                        @Override
                                        public void visitIntInsn(final int opcode, final int operand) {
                                            events.add(InsnEvent.withInt(opcode, operand));
                                        }

                                        @Override
                                        public void visitVarInsn(final int opcode, final int varIndex) {
                                            events.add(InsnEvent.withInt(opcode, varIndex));
                                        }

                                        @Override
                                        public void visitTypeInsn(final int opcode, final String type) {
                                            events.add(InsnEvent.type(opcode, type));
                                        }

                                        @Override
                                        public void visitFieldInsn(
                                                final int opcode,
                                                final String owner,
                                                final String fName,
                                                final String fDesc) {
                                            events.add(InsnEvent.method(opcode, owner, fName, fDesc));
                                        }

                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String owner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean isInterface) {
                                            events.add(InsnEvent.method(opcode, owner, mName, mDesc));
                                        }

                                        @Override
                                        public void visitJumpInsn(
                                                final int opcode, final org.objectweb.asm.Label label) {
                                            events.add(InsnEvent.plain(opcode));
                                        }

                                        @Override
                                        public void visitLdcInsn(final Object value) {
                                            events.add(InsnEvent.ldc(value));
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        final ParsedClass parsed = new ParsedClass(
                superHolder[0], List.copyOf(interfaces), fieldAccess, methodAccess, methodSignature, methodInsns);
        cache.put(internalName, parsed);
        return parsed;
    }

    private static Map<String, JsonNode> loadSelectorsByAlias(final Path recordPath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(recordPath));
        final Map<String, JsonNode> map = new LinkedHashMap<>();
        for (final JsonNode sel : root.path("selectors")) {
            final String alias = sel.path("alias").asText("");
            if (!alias.isEmpty()) {
                map.put(alias, sel);
            }
        }
        return map;
    }

    private static List<String> loadReviewedVersions() throws IOException {
        final Path reviewedReleasesPath =
                EditorSelectorContractTestPaths.projectRoot().resolve("compatibility/cubism/reviewed-releases.json");
        assertTrue(Files.isRegularFile(reviewedReleasesPath), "Missing " + reviewedReleasesPath);
        final JsonNode releases = MAPPER.readTree(reviewedReleasesPath.toFile()).path("releases");
        final List<String> versions = new ArrayList<>();
        for (final JsonNode release : releases) {
            final String v = release.path("version").asText("");
            assertFalse(v.isBlank(), "Blank version in reviewed-releases.json");
            versions.add(v);
        }
        return versions;
    }

    private static JsonNode loadMediaContracts() throws IOException {
        try (InputStream in =
                MediaExportBytecodeSemanticVerificationTest.class.getResourceAsStream(MEDIA_CONTRACTS_RESOURCE)) {
            assertNotNull(in, "Missing classpath resource " + MEDIA_CONTRACTS_RESOURCE);
            return MAPPER.readTree(in);
        }
    }

    private static JsonNode findContractProfile(final JsonNode contractsRoot, final String version) {
        for (final JsonNode profile : contractsRoot.path("profiles")) {
            final String range = profile.path("versions").asText("");
            final int sep = range.indexOf("..");
            if (sep <= 0) continue;
            final String minV = range.substring(0, sep);
            final String maxV = range.substring(sep + 2);
            if (compareVersions(version, minV) >= 0 && compareVersions(version, maxV) <= 0) {
                return profile;
            }
        }
        return null;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] a = left.split("\\.");
        final String[] b = right.split("\\.");
        for (int i = 0; i < 3; i++) {
            final int cmp = Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]));
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private static Path resolveCubismRefRoot() {
        for (final String prop : List.of("turboism.cubismRefRoot", "turboism.test.cubismRefDir")) {
            final String value = System.getProperty(prop, "");
            if (!value.isBlank()) {
                return Path.of(value);
            }
        }
        for (final String env : List.of("TURBOISM_CUBISM_REF_ROOT", "TURBOISM_CUBISM_REF")) {
            final String value = System.getenv(env);
            if (value != null && !value.isBlank()) {
                return Path.of(value);
            }
        }
        return null;
    }
}
