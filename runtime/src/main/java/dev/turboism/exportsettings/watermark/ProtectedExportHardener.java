package dev.turboism.exportsettings.watermark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.Sha256;
import dev.turboism.exportsettings.moc3.Moc3ArtMeshMerger;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Post-export staged-artifact hardener applying zero-compatibility-loss obfuscation, safe
 * ArtMesh merging, texture-atlas scrambling, and dual-channel forensic watermarking.
 *
 * <p>Operates strictly on task-owned staging files after native export completes and before
 * {@code ProtectedExportStaging.validate} verifies the resulting {@code .moc3} through the
 * official Cubism Core runtime and behavior oracle.</p>
 */
public final class ProtectedExportHardener {

    private static final String PART_ID_PREFIX = "Part_";
    private static final String PARAM_ID_PREFIX = "P_";
    private static final String GLUE_ID_PREFIX = "Glue_";
    private static final String DEFORMER_ID_PREFIX = "Def_";
    private static final int INITIAL_HASH_LENGTH = 16;
    private static final int MAX_ID_LENGTH = Moc3Binary.MAX_ID_UTF8_BYTES;
    private static final String MOC3_SUFFIX = ".moc3";
    private static final String MODEL3_SUFFIX = ".model3.json";
    private static final String PHYSICS3_SUFFIX = ".physics3.json";
    private static final String CDI3_SUFFIX = ".cdi3.json";
    private static final String POSE3_SUFFIX = ".pose3.json";
    private static final String EXP3_SUFFIX = ".exp3.json";
    private static final String MOTION3_SUFFIX = ".motion3.json";
    private static final String PNG_SUFFIX = ".png";
    private static final String FIELD_FILE_REFERENCES = "FileReferences";
    private static final String FIELD_DISPLAY_INFO = "DisplayInfo";
    private static final String FIELD_TEXTURES = "Textures";
    private static final String FIELD_GROUPS = "Groups";
    private static final String FIELD_TARGET = "Target";
    private static final String FIELD_IDS = "Ids";
    private static final String FIELD_ID = "Id";
    private static final String FIELD_PARAMETERS = "Parameters";
    private static final String FIELD_PARAMETER_GROUPS = "ParameterGroups";
    private static final String FIELD_PARTS = "Parts";
    private static final String FIELD_PHYSICS_SETTINGS = "PhysicsSettings";
    private static final String FIELD_PHYSICS_SETTINGS_CAMEL = "physicsSettings";
    private static final String FIELD_INPUT = "Input";
    private static final String FIELD_OUTPUT = "Output";
    private static final String FIELD_SOURCE = "Source";
    private static final String FIELD_DESTINATION = "Destination";
    private static final String TARGET_PARAMETER = "Parameter";
    private static final String TARGET_PART = "Part";

    /** Standard host face-tracking and expression parameter prefixes never treated as internal physics outputs. */
    private static final List<String> STANDARD_EXTERNAL_PARAM_PREFIXES = List.of(
            "ParamAngle",
            "ParamEye",
            "ParamBrow",
            "ParamMouth",
            "ParamCheek",
            "ParamTere",
            "ParamBodyAngle",
            "ParamBreath",
            "ParamFace",
            "ParamArm",
            "ParamHand",
            "ParamLeg",
            "ParamShoulder",
            "ParamBase");

    private static final ObjectMapper JSON = RuntimeJson.standard();

    private ProtectedExportHardener() {}

    /**
     * Updated expectations and diagnostics produced by one hardening pass.
     *
     * @param stagedPaths updated list of staged output paths
     * @param expectedDrawableIds expected drawable IDs after hardening
     * @param expectedParameters expected parameter definitions after hardening
     * @param parameterIdRemap original-to-obfuscated parameter ID remap
     * @param expectedPartIds expected part IDs after hardening
     * @param expectedGlueIds expected glue IDs after hardening
     * @param allowSurvivingDeformers whether surviving deformers are permitted
     * @param expectedDeformerIds expected surviving deformer IDs
     * @param mergeProvenance ArtMesh merge provenance by drawable ID
     * @param verifyGeometricWatermark whether geometric watermark verification is required
     * @param verifyTextureWatermark whether texture watermark verification is required
     * @param expectedWatermarkTagHex expected 48-bit watermark tag hex
     * @param expectedWatermarkFlags expected watermark flags bitmask
     * @param watermarkLedgerEntry watermark ledger entry, or {@code null}
     * @param preVerifiedWatermarks receipts already verified in memory prior to disk write
     * @param summary compact counters recorded for diagnostics
     */
    public record HardenedOutcome(
            List<String> stagedPaths,
            Set<String> expectedDrawableIds,
            Map<String, HardeningParameterExpectation> expectedParameters,
            Map<String, String> parameterIdRemap,
            Set<String> expectedPartIds,
            Set<String> expectedGlueIds,
            boolean allowSurvivingDeformers,
            Set<String> expectedDeformerIds,
            Map<String, List<Moc3ArtMeshMerger.MergedSlice>> mergeProvenance,
            boolean verifyGeometricWatermark,
            boolean verifyTextureWatermark,
            String expectedWatermarkTagHex,
            int expectedWatermarkFlags,
            ProtectedExportWatermarkLedger.Entry watermarkLedgerEntry,
            ProtectedExportWatermarkReceipts.ReceiptSet preVerifiedWatermarks,
            Summary summary) {

        /**
         * Normalizes {@code preVerifiedWatermarks} to an empty receipt set when null.
         *
         * @param stagedPaths updated list of staged output paths
         * @param expectedDrawableIds expected drawable IDs after hardening
         * @param expectedParameters expected parameter definitions after hardening
         * @param parameterIdRemap original-to-obfuscated parameter ID remap
         * @param expectedPartIds expected part IDs after hardening
         * @param expectedGlueIds expected glue IDs after hardening
         * @param allowSurvivingDeformers whether surviving deformers are permitted
         * @param expectedDeformerIds expected surviving deformer IDs
         * @param mergeProvenance ArtMesh merge provenance by drawable ID
         * @param verifyGeometricWatermark whether geometric watermark verification is required
         * @param verifyTextureWatermark whether texture watermark verification is required
         * @param expectedWatermarkTagHex expected 48-bit watermark tag hex
         * @param expectedWatermarkFlags expected watermark flags bitmask
         * @param watermarkLedgerEntry watermark ledger entry, or {@code null}
         * @param preVerifiedWatermarks receipts already verified in memory prior to disk write
         * @param summary compact counters recorded for diagnostics
         */
        public HardenedOutcome {
            preVerifiedWatermarks = preVerifiedWatermarks == null
                    ? ProtectedExportWatermarkReceipts.ReceiptSet.EMPTY
                    : preVerifiedWatermarks;
        }
    }

    /**
     * Compact counters recorded in diagnostics logs after hardening completes.
     *
     * @param partsFlattened number of part hierarchies flattened
     * @param partsObfuscated number of part IDs obfuscated
     * @param internalParamsObfuscated number of internal parameter IDs obfuscated
     * @param gluesObfuscated number of glue IDs obfuscated
     * @param deformersObfuscated number of deformer IDs obfuscated
     * @param atlasPagesScrambled number of texture atlas pages scrambled
     * @param artMeshesBefore ArtMesh count before merging
     * @param artMeshesAfter ArtMesh count after merging
     * @param visibleWatermarkPages number of texture pages stamped with visible watermarks
     * @param visibleWatermarkPlacements number of visible watermark placements written
     * @param geometricWatermarkBits number of geometric watermark bits embedded
     * @param textureWatermarkPages number of texture pages embedded with invisible watermarks
     * @param cdiDisposition disposition applied to {@code .cdi3.json}
     */
    public record Summary(
            int partsFlattened,
            int partsObfuscated,
            int internalParamsObfuscated,
            int gluesObfuscated,
            int deformersObfuscated,
            int atlasPagesScrambled,
            int artMeshesBefore,
            int artMeshesAfter,
            int visibleWatermarkPages,
            int visibleWatermarkPlacements,
            int geometricWatermarkBits,
            int textureWatermarkPages,
            String cdiDisposition) {}

    /**
     * Hardens the staged export directory according to {@code policy} using the current timestamp
     * and an empty model name for watermark template expansion.
     *
     * @param policy hardening policy flags and watermark settings
     * @param stagedDir root directory containing staged export artifacts
     * @param reportedPaths relative paths reported by the native exporter
     * @param modelSeed deterministic model seed for obfuscation and scrambling
     * @param expectedDrawableIds expected drawable IDs prior to hardening
     * @param stagedParameters expected parameters prior to hardening
     * @param expectedPartIds expected part IDs prior to hardening
     * @param expectedGlueIds expected glue IDs prior to hardening
     * @param allowSurvivingDeformers whether surviving deformers are permitted
     * @return updated expectations and diagnostics produced by hardening
     * @throws IOException if reading or writing staged artifacts fails
     */
    public static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> stagedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final boolean allowSurvivingDeformers)
            throws IOException {
        return harden(
                policy,
                stagedDir,
                reportedPaths,
                modelSeed,
                expectedDrawableIds,
                stagedParameters,
                expectedPartIds,
                expectedGlueIds,
                allowSurvivingDeformers,
                Instant.now(),
                "");
    }

    /**
     * Hardens the staged export directory according to {@code policy} and returns the updated
     * validation contract. Returns an unmodified pass-through outcome when {@code policy}
     * requests no post-export hardening.
     *
     * @param policy hardening policy flags and watermark settings
     * @param stagedDir root directory containing staged export artifacts
     * @param reportedPaths relative paths reported by the native exporter
     * @param modelSeed deterministic model seed for obfuscation and scrambling
     * @param expectedDrawableIds expected drawable IDs prior to hardening
     * @param stagedParameters expected parameters prior to hardening
     * @param expectedPartIds expected part IDs prior to hardening
     * @param expectedGlueIds expected glue IDs prior to hardening
     * @param allowSurvivingDeformers whether surviving deformers are permitted
     * @param exportedAt export timestamp for watermark template expansion
     * @param modelName model name for watermark template expansion
     * @return updated expectations and diagnostics produced by hardening
     * @throws IOException if reading or writing staged artifacts fails
     */
    public static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> stagedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final boolean allowSurvivingDeformers,
            final Instant exportedAt,
            final String modelName)
            throws IOException {
        return harden(
                policy,
                stagedDir,
                reportedPaths,
                modelSeed,
                expectedDrawableIds,
                stagedParameters,
                expectedPartIds,
                expectedGlueIds,
                allowSurvivingDeformers,
                exportedAt,
                modelName,
                List.of(),
                ProtectedExportTextureEncoder.FAST_PNG_WRITER);
    }

    /**
     * Hardens the staged export directory using optional pre-extracted in-memory texture pages,
     * keeping all texture modifications in memory and encoding dirty pages once in parallel.
     *
     * @param policy hardening policy flags and watermark settings
     * @param stagedDir root directory containing staged export artifacts
     * @param reportedPaths relative paths reported by the native exporter
     * @param modelSeed deterministic model seed for obfuscation and scrambling
     * @param expectedDrawableIds expected drawable IDs prior to hardening
     * @param stagedParameters expected parameters prior to hardening
     * @param expectedPartIds expected part IDs prior to hardening
     * @param expectedGlueIds expected glue IDs prior to hardening
     * @param allowSurvivingDeformers whether surviving deformers are permitted
     * @param exportedAt export timestamp for watermark template expansion
     * @param modelName model name for watermark template expansion
     * @param preloadedTextures optional preloaded in-memory texture pages
     * @return updated expectations and diagnostics produced by hardening
     * @throws IOException if reading or writing staged artifacts fails
     */
    public static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> stagedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final boolean allowSurvivingDeformers,
            final Instant exportedAt,
            final String modelName,
            final List<ProtectedExportTexturePage> preloadedTextures)
            throws IOException {
        return harden(
                policy,
                stagedDir,
                reportedPaths,
                modelSeed,
                expectedDrawableIds,
                stagedParameters,
                expectedPartIds,
                expectedGlueIds,
                allowSurvivingDeformers,
                exportedAt,
                modelName,
                preloadedTextures,
                false,
                ProtectedExportTextureEncoder.FAST_PNG_WRITER);
    }

    /**
     * Test seam accepting a custom {@link ProtectedExportTextureEncoder.PngWriter}.
     *
     * @param policy hardening policy flags and watermark settings
     * @param stagedDir root directory containing staged export artifacts
     * @param reportedPaths relative paths reported by the native exporter
     * @param modelSeed deterministic model seed for obfuscation and scrambling
     * @param expectedDrawableIds expected drawable IDs prior to hardening
     * @param stagedParameters expected parameters prior to hardening
     * @param expectedPartIds expected part IDs prior to hardening
     * @param expectedGlueIds expected glue IDs prior to hardening
     * @param allowSurvivingDeformers whether surviving deformers are permitted
     * @param exportedAt export timestamp for watermark template expansion
     * @param modelName model name for watermark template expansion
     * @param preloadedTextures optional preloaded in-memory texture pages
     * @param pngWriter custom PNG writer for dirty texture pages
     * @return updated expectations and diagnostics produced by hardening
     * @throws IOException if reading or writing staged artifacts fails
     */
    public static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> stagedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final boolean allowSurvivingDeformers,
            final Instant exportedAt,
            final String modelName,
            final List<ProtectedExportTexturePage> preloadedTextures,
            final ProtectedExportTextureEncoder.PngWriter pngWriter)
            throws IOException {
        return harden(
                policy,
                stagedDir,
                reportedPaths,
                modelSeed,
                expectedDrawableIds,
                stagedParameters,
                expectedPartIds,
                expectedGlueIds,
                allowSurvivingDeformers,
                exportedAt,
                modelName,
                preloadedTextures,
                false,
                pngWriter);
    }

    /**
     * Hardens staged artifacts and optionally releases preloaded texture buffers as each dirty page
     * finishes PNG encoding.
     *
     * @param policy hardening policy flags and watermark settings
     * @param stagedDir root directory containing staged export artifacts
     * @param reportedPaths relative paths reported by the native exporter
     * @param modelSeed deterministic model seed for obfuscation and scrambling
     * @param expectedDrawableIds expected drawable IDs prior to hardening
     * @param stagedParameters expected parameters prior to hardening
     * @param expectedPartIds expected part IDs prior to hardening
     * @param expectedGlueIds expected glue IDs prior to hardening
     * @param allowSurvivingDeformers whether surviving deformers are permitted
     * @param exportedAt export timestamp for watermark template expansion
     * @param modelName model name for watermark template expansion
     * @param preloadedTextures optional preloaded in-memory texture pages
     * @param releasePagesAfterWrite whether to release pixel buffers as pages finish encoding
     * @param pngWriter PNG writer for dirty texture pages
     * @return updated expectations and diagnostics produced by hardening
     * @throws IOException if reading or writing staged artifacts fails
     */
    public static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> stagedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final boolean allowSurvivingDeformers,
            final Instant exportedAt,
            final String modelName,
            final List<ProtectedExportTexturePage> preloadedTextures,
            final boolean releasePagesAfterWrite,
            final ProtectedExportTextureEncoder.PngWriter pngWriter)
            throws IOException {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(stagedDir, "stagedDir");
        Objects.requireNonNull(reportedPaths, "reportedPaths");
        Objects.requireNonNull(pngWriter, "pngWriter");
        final List<ProtectedExportTexturePage> preloaded = preloadedTextures == null ? List.of() : preloadedTextures;

        if (!policy.requiresPostExportHardening()) {
            if (!preloaded.isEmpty()) {
                if (releasePagesAfterWrite) {
                    ProtectedExportTextureEncoder.writeAndReleaseDirtyPages(preloaded, pngWriter);
                } else {
                    ProtectedExportTextureEncoder.writeDirtyPages(preloaded, pngWriter);
                }
            }
            return new HardenedOutcome(
                    List.copyOf(reportedPaths),
                    expectedDrawableIds,
                    stagedParameters,
                    Map.of(),
                    expectedPartIds,
                    expectedGlueIds,
                    allowSurvivingDeformers,
                    Set.of(),
                    Map.of(),
                    false,
                    false,
                    "",
                    0,
                    null,
                    ProtectedExportWatermarkReceipts.ReceiptSet.EMPTY,
                    new Summary(
                            0,
                            0,
                            0,
                            0,
                            0,
                            0,
                            expectedDrawableIds.size(),
                            expectedDrawableIds.size(),
                            0,
                            0,
                            0,
                            0,
                            "keep"));
        }

        final Path normalizedRoot = stagedDir.toAbsolutePath().normalize();
        final Map<Path, ProtectedExportTexturePage> preloadedByPath = new LinkedHashMap<>();
        for (ProtectedExportTexturePage page : preloaded) {
            if (page == null) {
                continue;
            }
            if (!page.path().startsWith(normalizedRoot)) {
                throw new IOException("preloaded texture escaped staging root: " + page.path());
            }
            preloadedByPath.put(page.path(), page);
        }

        final List<Path> stagedFiles = new ArrayList<>(reportedPaths.size());
        Path mocPath = null;
        Path modelJsonPath = null;
        Path physicsJsonPath = null;
        Path cdiJsonPath = null;
        final List<Path> poseJsonPaths = new ArrayList<>();
        final List<Path> expJsonPaths = new ArrayList<>();
        final List<Path> motionJsonPaths = new ArrayList<>();

        for (String reported : reportedPaths) {
            final Path resolved = Path.of(reported).toAbsolutePath().normalize();
            if (!resolved.startsWith(normalizedRoot)
                    || (!preloadedByPath.containsKey(resolved) && !Files.isRegularFile(resolved))) {
                throw new IOException("staged file missing or escaped root: " + reported);
            }
            stagedFiles.add(resolved);
            final String lower = resolved.getFileName().toString().toLowerCase(Locale.ROOT);
            if (lower.endsWith(MOC3_SUFFIX)) {
                mocPath = resolved;
            } else if (lower.endsWith(MODEL3_SUFFIX)) {
                modelJsonPath = resolved;
            } else if (lower.endsWith(PHYSICS3_SUFFIX)) {
                physicsJsonPath = resolved;
            } else if (lower.endsWith(CDI3_SUFFIX)) {
                cdiJsonPath = resolved;
            } else if (lower.endsWith(POSE3_SUFFIX)) {
                poseJsonPaths.add(resolved);
            } else if (lower.endsWith(EXP3_SUFFIX)) {
                expJsonPaths.add(resolved);
            } else if (lower.endsWith(MOTION3_SUFFIX)) {
                motionJsonPaths.add(resolved);
            }
        }
        if (mocPath == null) {
            throw new IOException("staged moc3 missing");
        }

        final byte[] rawMoc = Files.readAllBytes(mocPath);
        if (!Moc3Binary.hasMoc3Magic(rawMoc)) {
            throw new IOException("staged moc3 lacks MOC3 header");
        }
        final String effectiveSeed = (modelSeed == null || modelSeed.isBlank()) ? Sha256.hex(rawMoc) : modelSeed;
        Moc3Binary moc = Moc3Binary.wrapOwned(rawMoc);

        // Gather external JSON references so externally driven IDs stay intact.
        final Set<String> modelGroupParams = new LinkedHashSet<>();
        final Set<String> modelGroupParts = new LinkedHashSet<>();
        final List<Path> texturePaths = new ArrayList<>();
        ObjectNode modelJsonRoot = null;
        boolean modelJsonDirty = false;
        if (modelJsonPath != null) {
            final JsonNode parsed = JSON.readTree(Files.readAllBytes(modelJsonPath));
            if (parsed instanceof ObjectNode obj) {
                modelJsonRoot = obj;
                ProtectedExportMetadataObfuscator.collectModelJsonReferences(
                        obj,
                        modelJsonPath.getParent(),
                        normalizedRoot,
                        modelGroupParams,
                        modelGroupParts,
                        texturePaths);
            }
        }
        if (texturePaths.isEmpty()) {
            // Fall back to staged PNG textures when native export omitted .model3.json.
            stagedFiles.stream()
                    .filter(path -> path.getFileName()
                            .toString()
                            .toLowerCase(Locale.ROOT)
                            .endsWith(PNG_SUFFIX))
                    .sorted()
                    .forEach(texturePaths::add);
        }

        final Set<String> poseOrMotionParts = new LinkedHashSet<>();
        final Set<String> expOrMotionParams = new LinkedHashSet<>();
        for (Path posePath : poseJsonPaths) {
            ProtectedExportMetadataObfuscator.collectPosePartIds(posePath, poseOrMotionParts);
        }
        for (Path expPath : expJsonPaths) {
            ProtectedExportMetadataObfuscator.collectExpressionParamIds(expPath, expOrMotionParams);
        }
        for (Path motionPath : motionJsonPaths) {
            ProtectedExportSidecarJson.collectMotionReferences(JSON, motionPath, expOrMotionParams, poseOrMotionParts);
        }

        // Step 1: Obfuscate internal physics-output-only Parameter IDs synchronously across .moc3 and .physics3.json.
        final Map<String, String> paramRemap = new LinkedHashMap<>();
        int internalParamsObfuscated = 0;
        if (policy.obfuscateInternalParameters() && physicsJsonPath != null) {
            final Set<String> pinnedParams = new LinkedHashSet<>(policy.preserveParameterIds());
            pinnedParams.addAll(modelGroupParams);
            pinnedParams.addAll(expOrMotionParams);
            internalParamsObfuscated = ProtectedExportMetadataObfuscator.obfuscateInternalPhysicsParameters(
                    moc, physicsJsonPath, effectiveSeed, pinnedParams, paramRemap);
        }

        // Step 2: Flatten safe organizational Part hierarchy and obfuscate non-preserved Part IDs.
        final List<String> preHardenPartIds = moc.partIds();
        int partsFlattened = 0;
        int partsObfuscated = 0;
        final Map<String, String> partRemap = new LinkedHashMap<>();
        if (moc.partCount() > 0) {
            if (policy.flattenPartHierarchy()) {
                final Set<String> flattenExcludedParts = new LinkedHashSet<>(policy.preservePartIds());
                flattenExcludedParts.addAll(modelGroupParts);
                flattenExcludedParts.addAll(poseOrMotionParts);
                partsFlattened = ProtectedExportMetadataObfuscator.flattenSafePartHierarchy(moc, flattenExcludedParts);
            }
            if (policy.obfuscateParts()) {
                partsObfuscated = ProtectedExportMetadataObfuscator.obfuscatePartIds(
                        moc, effectiveSeed, policy.preservePartIds(), partRemap);
                if (!partRemap.isEmpty()) {
                    if (modelJsonRoot != null
                            && ProtectedExportMetadataObfuscator.rewriteModelJsonGroupIds(
                                    modelJsonRoot, TARGET_PART, partRemap)) {
                        modelJsonDirty = true;
                    }
                    for (Path posePath : poseJsonPaths) {
                        ProtectedExportMetadataObfuscator.rewritePosePartIds(posePath, partRemap);
                    }
                    for (Path motionPath : motionJsonPaths) {
                        ProtectedExportSidecarJson.rewriteMotionPartIds(JSON, motionPath, partRemap);
                    }
                }
            }
        }

        // Step 3: Obfuscate Glue IDs and (in hybrid mode) any surviving Deformer IDs.
        final List<String> preHardenGlueIds = moc.glueIds();
        final boolean gluesAuthorized = expectedGlueIds.containsAll(preHardenGlueIds);
        int gluesObfuscated = 0;
        final Set<String> updatedGlueIds = new LinkedHashSet<>();
        if (moc.glueCount() > 0 && gluesAuthorized) {
            if (policy.obfuscateGlueIds()) {
                gluesObfuscated =
                        ProtectedExportMetadataObfuscator.obfuscateGlueIds(moc, effectiveSeed, updatedGlueIds);
            } else {
                updatedGlueIds.addAll(preHardenGlueIds);
            }
        } else if (!gluesAuthorized) {
            updatedGlueIds.addAll(expectedGlueIds);
        }

        int deformersObfuscated = 0;
        final Set<String> updatedDeformerIds = new LinkedHashSet<>();
        if (moc.deformerCount() > 0) {
            if (allowSurvivingDeformers) {
                deformersObfuscated =
                        ProtectedExportMetadataObfuscator.obfuscateDeformerIds(moc, effectiveSeed, updatedDeformerIds);
            } else {
                updatedDeformerIds.addAll(moc.deformerIds());
            }
        }

        // Step 4: Strip or filter .cdi3.json and keep .model3.json FileReferences consistent.
        String cdiDisposition = "keep";
        final List<String> updatedPaths = new ArrayList<>(reportedPaths);
        if (cdiJsonPath != null && policy.cdiMode() != ProtectedExportHardeningPolicy.CdiMode.KEEP) {
            if (policy.cdiMode() == ProtectedExportHardeningPolicy.CdiMode.STRIP) {
                if (modelJsonRoot != null
                        && ProtectedExportMetadataObfuscator.removeModelJsonDisplayInfo(modelJsonRoot)) {
                    modelJsonDirty = true;
                }
                Files.deleteIfExists(cdiJsonPath);
                final Path removed = cdiJsonPath;
                updatedPaths.removeIf(
                        p -> Path.of(p).toAbsolutePath().normalize().equals(removed));
                cdiDisposition = "stripped";
            } else if (policy.cdiMode() == ProtectedExportHardeningPolicy.CdiMode.FILTER_EXTERNAL) {
                ProtectedExportMetadataObfuscator.filterCdiJsonExternalOnly(cdiJsonPath, paramRemap.keySet());
                cdiDisposition = "filtered";
            }
        }
        if (modelJsonDirty && modelJsonPath != null && modelJsonRoot != null) {
            JSON.writerWithDefaultPrettyPrinter().writeValue(modelJsonPath.toFile(), modelJsonRoot);
        }

        final List<ProtectedExportTexturePage> texturePages = new ArrayList<>(texturePaths.size());
        for (Path texturePath : texturePaths) {
            final ProtectedExportTexturePage existing = preloadedByPath.get(texturePath);
            texturePages.add(existing != null ? existing : ProtectedExportTexturePage.fromDisk(texturePath));
        }

        // Step 5: Scramble texture-atlas islands with lossless 90-degree rotations before ArtMesh merging.
        int atlasPagesScrambled = 0;
        if (policy.scrambleTextureAtlas() && !texturePages.isEmpty()) {
            final ProtectedExportAtlasScrambler.ScrambleResult scramble =
                    ProtectedExportAtlasScrambler.scramblePages(moc, texturePages, effectiveSeed);
            atlasPagesScrambled = scramble.pagesScrambled();
        }

        // Step 6: Conservatively merge adjacent compatible ArtMeshes while preserving exact render order.
        final int artMeshesBefore = moc.artMeshCount();
        int artMeshesAfter = artMeshesBefore;
        Set<String> updatedDrawableIds = expectedDrawableIds;
        Map<String, List<Moc3ArtMeshMerger.MergedSlice>> mergeProvenance = Map.of();
        if (policy.mergeArtMeshes() && artMeshesBefore > 1) {
            final Moc3ArtMeshMerger.MergeResult mergeResult = Moc3ArtMeshMerger.merge(moc);
            if (mergeResult.merged()) {
                moc = Moc3Binary.wrapOwned(mergeResult.mocBytes());
                artMeshesAfter = mergeResult.mergedArtMeshCount();
                updatedDrawableIds = Set.copyOf(moc.artMeshIds());
                mergeProvenance = mergeResult.provenanceByDrawableId();
            }
        }

        final Instant effectiveExportedAt = exportedAt == null ? Instant.now() : exportedAt;
        final ProtectedExportWatermarkTemplate.Context templateContext = new ProtectedExportWatermarkTemplate.Context(
                effectiveExportedAt,
                effectiveSeed,
                modelName,
                policy.watermarkAuthor(),
                policy.watermarkRecipient(),
                policy.watermarkNote());

        // Step 6.5: Stamp visible gap-adaptive text inside empty texture gutters before invisible PNG embedding.
        int visibleWatermarkPages = 0;
        int visibleWatermarkPlacements = 0;
        if (policy.visibleWatermarkEnabled() && !texturePages.isEmpty()) {
            final String resolvedVisibleText = ProtectedExportWatermarkTemplate.expandPlaceholdersOnly(
                    policy.visibleWatermarkText(), templateContext, ProtectedExportVisibleWatermark.DEFAULT_TEXT);
            final ProtectedExportVisibleWatermark.ApplyResult visibleResult =
                    ProtectedExportVisibleWatermark.applyToPages(
                            moc,
                            texturePages,
                            resolvedVisibleText,
                            policy.visibleWatermarkColor(),
                            policy.visibleWatermarkOpacity());
            visibleWatermarkPages = visibleResult.pagesWatermarked();
            visibleWatermarkPlacements = visibleResult.totalPlacements();
        }

        // Step 7: Embed dual-channel invisible forensic watermark (.moc3 spatial-cell QIM + texture PNG tiled LSB).
        boolean verifyGeoWatermark = false;
        boolean verifyTexWatermark = false;
        boolean geoPreVerifiedInMemory = false;
        String expectedWatermarkTagHex = "";
        int expectedWatermarkFlags = 0;
        int geoCoveredBits = 0;
        int texWatermarkedPages = 0;
        ProtectedExportWatermarkLedger.Entry watermarkLedgerEntry = null;
        final List<Path> preVerifiedTextureCandidates = new ArrayList<>();
        if (policy.watermarkEnabled()) {
            final ProtectedExportWatermarkTemplate.ResolvedPayload resolvedPayload =
                    ProtectedExportWatermarkTemplate.resolve(policy.watermarkPayload(), templateContext);
            expectedWatermarkFlags = resolvedPayload.flags();
            final String watermarkMaterial = resolvedPayload.resolvedText();
            expectedWatermarkTagHex =
                    ProtectedExportWatermark.computeTagHex(watermarkMaterial, policy.watermarkSecret());
            final byte[] frame = ProtectedExportWatermark.buildFrame(
                    watermarkMaterial, policy.watermarkSecret(), expectedWatermarkFlags);

            final ProtectedExportWatermark.GeometricEmbedStats geoStats =
                    ProtectedExportWatermark.embedInMoc3(moc, frame);
            geoCoveredBits = geoStats.coveredBits();
            verifyGeoWatermark = geoCoveredBits == ProtectedExportWatermark.FRAME_BITS;
            if (verifyGeoWatermark) {
                geoPreVerifiedInMemory = ProtectedExportWatermark.extractFromMoc3(moc)
                        .matchesTag(expectedWatermarkFlags, expectedWatermarkTagHex);
            }

            final List<ProtectedExportWatermark.TextureEmbedStats> texStatsPerPage =
                    ProtectedExportPageExecutor.executePages(
                            texturePages.size(),
                            page -> {
                                final ProtectedExportTexturePage texPage = texturePages.get(page);
                                return (texPage != null && !texPage.isLoaded()) ? 16L * 1024L * 1024L : 0L;
                            },
                            () -> null,
                            (page, ignoredWorkspace) -> {
                                final ProtectedExportTexturePage texPage = texturePages.get(page);
                                if (texPage == null || !texPage.ensureLoaded()) {
                                    return null;
                                }
                                return ProtectedExportWatermark.embedInPixels(
                                        texPage.argb(), texPage.width(), texPage.height(), frame);
                            });
            final boolean canPreVerifyTextures = ProtectedExportTextureEncoder.isBuiltInLosslessWriter(pngWriter);
            for (int page = 0; page < texStatsPerPage.size(); page++) {
                final ProtectedExportWatermark.TextureEmbedStats texStats = texStatsPerPage.get(page);
                if (texStats == null) {
                    continue;
                }
                final ProtectedExportTexturePage texPage = texturePages.get(page);
                if (texStats.modifiedPixels() > 0) {
                    texPage.markDirty();
                }
                if (texStats.coveredBits() == ProtectedExportWatermark.FRAME_BITS) {
                    texWatermarkedPages++;
                    verifyTexWatermark = true;
                    if (canPreVerifyTextures
                            && preVerifiedTextureCandidates.isEmpty()
                            && ProtectedExportWatermark.extractFromPixels(
                                            texPage.argb(), texPage.width(), texPage.height())
                                    .matchesTag(expectedWatermarkFlags, expectedWatermarkTagHex)) {
                        preVerifiedTextureCandidates.add(
                                texPage.path().toAbsolutePath().normalize());
                    }
                }
            }
            if (verifyGeoWatermark || verifyTexWatermark) {
                watermarkLedgerEntry = new ProtectedExportWatermarkLedger.Entry(
                        expectedWatermarkTagHex,
                        expectedWatermarkFlags,
                        resolvedPayload.exportedAtIso(),
                        templateContext.modelName(),
                        effectiveSeed,
                        templateContext.author(),
                        templateContext.recipient(),
                        templateContext.note(),
                        resolvedPayload.template(),
                        resolvedPayload.resolvedText());
            }
        }

        // Flush all dirty in-memory texture pages in a single bounded parallel PNG encoding pass.
        final Map<Path, ProtectedExportTexturePage> pagesToFlush = new LinkedHashMap<>();
        for (ProtectedExportTexturePage page : texturePages) {
            if (page != null) {
                pagesToFlush.put(page.path(), page);
            }
        }
        for (ProtectedExportTexturePage page : preloaded) {
            if (page != null) {
                pagesToFlush.putIfAbsent(page.path(), page);
            }
        }
        final List<ProtectedExportTexturePage> flushList = new ArrayList<>(pagesToFlush.values());
        if (releasePagesAfterWrite) {
            texturePages.clear();
            preloadedByPath.clear();
            pagesToFlush.clear();
            if (preloadedTextures != null) {
                preloadedTextures.clear();
            }
            ProtectedExportTextureEncoder.writeAndReleaseDirtyPages(flushList, pngWriter);
        } else {
            ProtectedExportTextureEncoder.writeDirtyPages(flushList, pngWriter);
        }

        moc.writeTo(mocPath);
        final ProtectedExportWatermarkReceipts.ReceiptSet preVerifiedWatermarks =
                ProtectedExportWatermarkReceipts.recordWrittenReceipts(
                        mocPath,
                        moc.byteLength(),
                        geoPreVerifiedInMemory ? moc.sha256Hex() : null,
                        geoPreVerifiedInMemory,
                        preVerifiedTextureCandidates);

        // Assemble updated validation contracts reflecting every authorized rewrite.
        final Map<String, HardeningParameterExpectation> updatedParameters = new LinkedHashMap<>();
        for (Map.Entry<String, HardeningParameterExpectation> entry : stagedParameters.entrySet()) {
            final String finalId = paramRemap.getOrDefault(entry.getKey(), entry.getKey());
            final HardeningParameterExpectation prior = entry.getValue();
            updatedParameters.put(
                    finalId,
                    new HardeningParameterExpectation(
                            finalId,
                            prior.minimumValue(),
                            prior.maximumValue(),
                            prior.defaultValue(),
                            prior.repeat(),
                            prior.keys()));
        }

        // Honor hidden Parts legitimately omitted by native export while failing closed on unexpected IDs.
        final Set<String> updatedPartIds = new LinkedHashSet<>();
        final Collection<String> authorizedParts =
                expectedPartIds.containsAll(preHardenPartIds) ? preHardenPartIds : expectedPartIds;
        for (String origPartId : authorizedParts) {
            updatedPartIds.add(partRemap.getOrDefault(origPartId, origPartId));
        }

        return new HardenedOutcome(
                List.copyOf(updatedPaths),
                Set.copyOf(updatedDrawableIds),
                Map.copyOf(updatedParameters),
                Map.copyOf(paramRemap),
                Set.copyOf(updatedPartIds),
                Set.copyOf(updatedGlueIds),
                allowSurvivingDeformers,
                Set.copyOf(updatedDeformerIds),
                mergeProvenance,
                verifyGeoWatermark,
                verifyTexWatermark,
                expectedWatermarkTagHex,
                expectedWatermarkFlags,
                watermarkLedgerEntry,
                preVerifiedWatermarks,
                new Summary(
                        partsFlattened,
                        partsObfuscated,
                        internalParamsObfuscated,
                        gluesObfuscated,
                        deformersObfuscated,
                        atlasPagesScrambled,
                        artMeshesBefore,
                        artMeshesAfter,
                        visibleWatermarkPages,
                        visibleWatermarkPlacements,
                        geoCoveredBits,
                        texWatermarkedPages,
                        cdiDisposition));
    }
}
