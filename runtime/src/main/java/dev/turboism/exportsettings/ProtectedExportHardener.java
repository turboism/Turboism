package dev.turboism.exportsettings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.Sha256;
import dev.turboism.exportsettings.orchestration.ProtectedExportSidecarJson;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkReceipts;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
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
 * {@link ProtectedExportStaging#validate} verifies the resulting {@code .moc3} through the
 * official Cubism Core runtime and behavior oracle.</p>
 */
final class ProtectedExportHardener {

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
    private static final String FIELD_CURVES = "Curves";
    private static final String TARGET_PARAMETER = "Parameter";
    private static final String TARGET_PART = "Part";
    private static final String TARGET_PART_OPACITY = "PartOpacity";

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

    /** Updated expectations and diagnostics produced by one hardening pass. */
    record HardenedOutcome(
            List<String> stagedPaths,
            Set<String> expectedDrawableIds,
            Map<String, ProtectedExportStaging.ParameterExpectation> expectedParameters,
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

        HardenedOutcome {
            preVerifiedWatermarks = preVerifiedWatermarks == null
                    ? ProtectedExportWatermarkReceipts.ReceiptSet.EMPTY
                    : preVerifiedWatermarks;
        }
    }

    /** Compact counters recorded in diagnostics logs after hardening completes. */
    record Summary(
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
     */
    static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters,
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
     */
    static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters,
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
     */
    static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters,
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

    /** Test seam accepting a custom {@link ProtectedExportTextureEncoder.PngWriter}. */
    static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters,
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
     */
    static HardenedOutcome harden(
            final ProtectedExportHardeningPolicy policy,
            final Path stagedDir,
            final List<String> reportedPaths,
            final String modelSeed,
            final Set<String> expectedDrawableIds,
            final Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters,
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
                collectModelJsonReferences(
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
            collectPosePartIds(posePath, poseOrMotionParts);
        }
        for (Path expPath : expJsonPaths) {
            collectExpressionParamIds(expPath, expOrMotionParams);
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
            internalParamsObfuscated =
                    obfuscateInternalPhysicsParameters(moc, physicsJsonPath, effectiveSeed, pinnedParams, paramRemap);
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
                partsFlattened = flattenSafePartHierarchy(moc, flattenExcludedParts);
            }
            if (policy.obfuscateParts()) {
                partsObfuscated = obfuscatePartIds(moc, effectiveSeed, policy.preservePartIds(), partRemap);
                if (!partRemap.isEmpty()) {
                    if (modelJsonRoot != null && rewriteModelJsonGroupIds(modelJsonRoot, TARGET_PART, partRemap)) {
                        modelJsonDirty = true;
                    }
                    for (Path posePath : poseJsonPaths) {
                        rewritePosePartIds(posePath, partRemap);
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
                gluesObfuscated = obfuscateGlueIds(moc, effectiveSeed, updatedGlueIds);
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
                deformersObfuscated = obfuscateDeformerIds(moc, effectiveSeed, updatedDeformerIds);
            } else {
                updatedDeformerIds.addAll(moc.deformerIds());
            }
        }

        // Step 4: Strip or filter .cdi3.json and keep .model3.json FileReferences consistent.
        String cdiDisposition = "keep";
        final List<String> updatedPaths = new ArrayList<>(reportedPaths);
        if (cdiJsonPath != null && policy.cdiMode() != ProtectedExportHardeningPolicy.CdiMode.KEEP) {
            if (policy.cdiMode() == ProtectedExportHardeningPolicy.CdiMode.STRIP) {
                if (modelJsonRoot != null && removeModelJsonDisplayInfo(modelJsonRoot)) {
                    modelJsonDirty = true;
                }
                Files.deleteIfExists(cdiJsonPath);
                final Path removed = cdiJsonPath;
                updatedPaths.removeIf(
                        p -> Path.of(p).toAbsolutePath().normalize().equals(removed));
                cdiDisposition = "stripped";
            } else if (policy.cdiMode() == ProtectedExportHardeningPolicy.CdiMode.FILTER_EXTERNAL) {
                filterCdiJsonExternalOnly(cdiJsonPath, paramRemap.keySet());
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
        final Map<String, ProtectedExportStaging.ParameterExpectation> updatedParameters = new LinkedHashMap<>();
        for (Map.Entry<String, ProtectedExportStaging.ParameterExpectation> entry : stagedParameters.entrySet()) {
            final String finalId = paramRemap.getOrDefault(entry.getKey(), entry.getKey());
            final ProtectedExportStaging.ParameterExpectation prior = entry.getValue();
            updatedParameters.put(
                    finalId,
                    new ProtectedExportStaging.ParameterExpectation(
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

    private static int obfuscateInternalPhysicsParameters(
            final Moc3Binary moc,
            final Path physicsJsonPath,
            final String seed,
            final Set<String> pinnedParams,
            final Map<String, String> outRemap)
            throws IOException {
        final JsonNode parsed = JSON.readTree(Files.readAllBytes(physicsJsonPath));
        if (!(parsed instanceof ObjectNode root)) {
            return 0;
        }
        final JsonNode settingsNode = root.has(FIELD_PHYSICS_SETTINGS)
                ? root.get(FIELD_PHYSICS_SETTINGS)
                : root.get(FIELD_PHYSICS_SETTINGS_CAMEL);
        if (!(settingsNode instanceof ArrayNode settings)) {
            return 0;
        }
        final Set<String> outputDestinationIds = new LinkedHashSet<>();
        for (JsonNode setting : settings) {
            final JsonNode outputs = setting.get(FIELD_OUTPUT);
            if (outputs != null && outputs.isArray()) {
                for (JsonNode output : outputs) {
                    final JsonNode destination = output.get(FIELD_DESTINATION);
                    if (destination != null && TARGET_PARAMETER.equals(textOrNull(destination.get(FIELD_TARGET)))) {
                        final String id = textOrNull(destination.get(FIELD_ID));
                        if (id != null && !id.isBlank()) {
                            outputDestinationIds.add(id);
                        }
                    }
                }
            }
        }
        if (outputDestinationIds.isEmpty()) {
            return 0;
        }

        final List<String> paramIds = moc.parameterIds();
        final Set<String> reserved = new LinkedHashSet<>(paramIds);
        int count = 0;
        for (int i = 0; i < paramIds.size(); i++) {
            final String id = paramIds.get(i);
            if (!outputDestinationIds.contains(id) || pinnedParams.contains(id) || isStandardExternalParam(id)) {
                continue;
            }
            final String token = allocateToken(seed, "param", id, PARAM_ID_PREFIX, reserved);
            moc.writeParameterId(i, token);
            outRemap.put(id, token);
            count++;
        }
        if (count == 0) {
            return 0;
        }

        // Synchronize rewritten internal parameter IDs inside physics3.json Source and Destination entries.
        for (JsonNode setting : settings) {
            rewritePhysicsParamRefs(setting.get(FIELD_INPUT), FIELD_SOURCE, outRemap);
            rewritePhysicsParamRefs(setting.get(FIELD_OUTPUT), FIELD_DESTINATION, outRemap);
        }
        JSON.writerWithDefaultPrettyPrinter().writeValue(physicsJsonPath.toFile(), root);
        return count;
    }

    private static void rewritePhysicsParamRefs(
            final JsonNode arrayNode, final String refField, final Map<String, String> remap) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return;
        }
        for (JsonNode entry : arrayNode) {
            final JsonNode ref = entry.get(refField);
            if (ref instanceof ObjectNode refObj && TARGET_PARAMETER.equals(textOrNull(refObj.get(FIELD_TARGET)))) {
                final String current = textOrNull(refObj.get(FIELD_ID));
                final String replacement = current == null ? null : remap.get(current);
                if (replacement != null) {
                    refObj.put(FIELD_ID, replacement);
                }
            }
        }
    }

    private static boolean isStandardExternalParam(final String id) {
        for (String prefix : STANDARD_EXTERNAL_PARAM_PREFIXES) {
            if (id.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static int flattenSafePartHierarchy(final Moc3Binary moc, final Set<String> excludedPartIds) {
        final int partCount = moc.partCount();
        if (partCount <= 1) {
            return 0;
        }
        final List<String> partIds = moc.partIds();
        final int[] partKfCounts = moc.readIntSection(Moc3Binary.SEC_PARTS_KEYFORM_COUNTS, partCount);
        final int[] isVisible = moc.readIntSection(Moc3Binary.SEC_PARTS_IS_VISIBLE, partCount);
        final int[] isEnabled = moc.readIntSection(Moc3Binary.SEC_PARTS_IS_ENABLED, partCount);
        final int[] parentParts = moc.readIntSection(Moc3Binary.SEC_PARTS_PARENT_PART_INDICES, partCount);

        final boolean[] inDrawOrderGroup = new boolean[partCount];
        final int dogoCount = moc.drawOrderGroupObjectCount();
        if (dogoCount > 0) {
            final int[] dogoTypes = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES, dogoCount);
            final int[] dogoIndices = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES, dogoCount);
            for (int i = 0; i < dogoCount; i++) {
                if (dogoTypes[i] != Moc3Binary.DRAW_ORDER_OBJECT_TYPE_ART_MESH) {
                    final int idx = dogoIndices[i];
                    if (idx >= 0 && idx < partCount) {
                        inDrawOrderGroup[idx] = true;
                    }
                }
            }
        }

        final boolean[] safe = new boolean[partCount];
        for (int p = 0; p < partCount; p++) {
            safe[p] = !excludedPartIds.contains(partIds.get(p))
                    && isVisible[p] != 0
                    && isEnabled[p] != 0
                    && partKfCounts[p] <= 1
                    && !inDrawOrderGroup[p]
                    && !moc.partHasExtendedComposition(p);
        }
        // Any descendant of an unsafe part must stay attached to its hierarchy so toggles/offscreen state persist.
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int p = 0; p < partCount; p++) {
                if (!safe[p]) {
                    continue;
                }
                final int parent = parentParts[p];
                if (parent >= 0 && parent < partCount && !safe[parent]) {
                    safe[p] = false;
                    changed = true;
                }
            }
        }

        int anchorPart = -1;
        for (int p = 0; p < partCount; p++) {
            if (safe[p]) {
                anchorPart = p;
                break;
            }
        }
        if (anchorPart < 0) {
            return 0;
        }

        int flattened = 0;
        final int[] updatedParents = Arrays.copyOf(parentParts, partCount);
        for (int p = 0; p < partCount; p++) {
            if (safe[p] && updatedParents[p] != -1) {
                updatedParents[p] = -1;
                flattened++;
            }
        }
        moc.writeIntSection(Moc3Binary.SEC_PARTS_PARENT_PART_INDICES, updatedParents);

        final int meshCount = moc.artMeshCount();
        if (meshCount > 0) {
            final int[] meshParents = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, meshCount);
            boolean meshParentsModified = false;
            for (int m = 0; m < meshCount; m++) {
                final int parent = meshParents[m];
                if (parent >= 0 && parent < partCount && safe[parent] && parent != anchorPart) {
                    meshParents[m] = anchorPart;
                    meshParentsModified = true;
                    flattened++;
                }
            }
            if (meshParentsModified) {
                moc.writeIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, meshParents);
            }
        }
        return flattened;
    }

    private static int obfuscatePartIds(
            final Moc3Binary moc,
            final String seed,
            final Set<String> preservePartIds,
            final Map<String, String> outRemap) {
        final List<String> partIds = moc.partIds();
        final Set<String> reserved = new LinkedHashSet<>(partIds);
        int obfuscated = 0;
        for (int p = 0; p < partIds.size(); p++) {
            final String id = partIds.get(p);
            if (preservePartIds.contains(id)) {
                continue;
            }
            final String token = allocateToken(seed, "part", id, PART_ID_PREFIX, reserved);
            moc.writePartId(p, token);
            outRemap.put(id, token);
            obfuscated++;
        }
        return obfuscated;
    }

    private static int obfuscateGlueIds(final Moc3Binary moc, final String seed, final Set<String> outFinalGlueIds) {
        final List<String> glueIds = moc.glueIds();
        final Set<String> reserved = new LinkedHashSet<>(glueIds);
        int obfuscated = 0;
        for (int g = 0; g < glueIds.size(); g++) {
            final String token = allocateToken(seed, "glue", glueIds.get(g), GLUE_ID_PREFIX, reserved);
            moc.writeGlueId(g, token);
            outFinalGlueIds.add(token);
            obfuscated++;
        }
        return obfuscated;
    }

    private static int obfuscateDeformerIds(
            final Moc3Binary moc, final String seed, final Set<String> outFinalDeformerIds) {
        final List<String> deformerIds = moc.deformerIds();
        final Set<String> reserved = new LinkedHashSet<>(deformerIds);
        int obfuscated = 0;
        for (int d = 0; d < deformerIds.size(); d++) {
            final String token = allocateToken(seed, "deformer", deformerIds.get(d), DEFORMER_ID_PREFIX, reserved);
            moc.writeDeformerId(d, token);
            outFinalDeformerIds.add(token);
            obfuscated++;
        }
        return obfuscated;
    }

    private static String allocateToken(
            final String seed,
            final String family,
            final String originalId,
            final String prefix,
            final Set<String> reserved) {
        final String hash = Sha256.hex((seed + ":" + family + ":" + originalId).getBytes(StandardCharsets.UTF_8));
        final int maxSuffix = Math.min(hash.length(), MAX_ID_LENGTH - prefix.length());
        for (int len = INITIAL_HASH_LENGTH; len <= maxSuffix; len++) {
            final String candidate = prefix + hash.substring(0, len);
            if (reserved.add(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("unable to allocate collision-free token for " + family);
    }

    private static void collectModelJsonReferences(
            final ObjectNode root,
            final Path modelParent,
            final Path stagedRoot,
            final Set<String> outGroupParams,
            final Set<String> outGroupParts,
            final List<Path> outTextures) {
        final JsonNode refs = root.get(FIELD_FILE_REFERENCES);
        if (refs != null && refs.isObject()) {
            final JsonNode textures = refs.get(FIELD_TEXTURES);
            if (textures != null && textures.isArray()) {
                for (JsonNode entry : textures) {
                    if (entry.isTextual()) {
                        final Path resolved = modelParent
                                .resolve(entry.asText())
                                .toAbsolutePath()
                                .normalize();
                        if (resolved.startsWith(stagedRoot)) {
                            outTextures.add(resolved);
                        }
                    }
                }
            }
        }
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups != null && groups.isArray()) {
            for (JsonNode group : groups) {
                final String target = textOrNull(group.get(FIELD_TARGET));
                final JsonNode ids = group.get(FIELD_IDS);
                if (ids == null || !ids.isArray()) {
                    continue;
                }
                for (JsonNode id : ids) {
                    if (!id.isTextual()) {
                        continue;
                    }
                    if (TARGET_PARAMETER.equals(target)) {
                        outGroupParams.add(id.asText());
                    } else if (TARGET_PART.equals(target)) {
                        outGroupParts.add(id.asText());
                    }
                }
            }
        }
    }

    private static boolean rewriteModelJsonGroupIds(
            final ObjectNode root, final String targetName, final Map<String, String> remap) {
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups == null || !groups.isArray()) {
            return false;
        }
        boolean modified = false;
        for (JsonNode group : groups) {
            if (!targetName.equals(textOrNull(group.get(FIELD_TARGET)))) {
                continue;
            }
            final JsonNode ids = group.get(FIELD_IDS);
            if (ids instanceof ArrayNode array) {
                for (int i = 0; i < array.size(); i++) {
                    final String current = textOrNull(array.get(i));
                    final String replacement = current == null ? null : remap.get(current);
                    if (replacement != null) {
                        array.set(i, replacement);
                        modified = true;
                    }
                }
            }
        }
        return modified;
    }

    private static boolean removeModelJsonDisplayInfo(final ObjectNode root) {
        final JsonNode refs = root.get(FIELD_FILE_REFERENCES);
        if (refs instanceof ObjectNode refsObj && refsObj.has(FIELD_DISPLAY_INFO)) {
            refsObj.remove(FIELD_DISPLAY_INFO);
            return true;
        }
        return false;
    }

    private static void filterCdiJsonExternalOnly(final Path cdiPath, final Set<String> obfuscatedOriginalParams)
            throws IOException {
        final JsonNode parsed = JSON.readTree(Files.readAllBytes(cdiPath));
        if (!(parsed instanceof ObjectNode root)) {
            return;
        }
        final ArrayNode keptParams = JSON.createArrayNode();
        final JsonNode params = root.get(FIELD_PARAMETERS);
        if (params != null && params.isArray()) {
            for (JsonNode entry : params) {
                final String id = textOrNull(entry.get(FIELD_ID));
                if (id != null && !obfuscatedOriginalParams.contains(id)) {
                    keptParams.add(entry);
                }
            }
        }
        root.set(FIELD_PARAMETERS, keptParams);
        root.set(FIELD_PARAMETER_GROUPS, JSON.createArrayNode());
        root.set(FIELD_PARTS, JSON.createArrayNode());
        JSON.writerWithDefaultPrettyPrinter().writeValue(cdiPath.toFile(), root);
    }

    private static void collectPosePartIds(final Path posePath, final Set<String> outPartIds) throws IOException {
        final JsonNode root = JSON.readTree(Files.readAllBytes(posePath));
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups == null || !groups.isArray()) {
            return;
        }
        for (JsonNode group : groups) {
            if (!group.isArray()) {
                continue;
            }
            for (JsonNode item : group) {
                final String id = textOrNull(item.get(FIELD_ID));
                if (id != null && !id.isBlank()) {
                    outPartIds.add(id);
                }
            }
        }
    }

    private static void rewritePosePartIds(final Path posePath, final Map<String, String> remap) throws IOException {
        final JsonNode parsed = JSON.readTree(Files.readAllBytes(posePath));
        if (!(parsed instanceof ObjectNode root)) {
            return;
        }
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups == null || !groups.isArray()) {
            return;
        }
        boolean modified = false;
        for (JsonNode group : groups) {
            if (!group.isArray()) {
                continue;
            }
            for (JsonNode item : group) {
                if (item instanceof ObjectNode itemObj) {
                    final String current = textOrNull(itemObj.get(FIELD_ID));
                    final String replacement = current == null ? null : remap.get(current);
                    if (replacement != null) {
                        itemObj.put(FIELD_ID, replacement);
                        modified = true;
                    }
                }
            }
        }
        if (modified) {
            JSON.writerWithDefaultPrettyPrinter().writeValue(posePath.toFile(), root);
        }
    }

    private static void collectExpressionParamIds(final Path expPath, final Set<String> outParamIds)
            throws IOException {
        final JsonNode root = JSON.readTree(Files.readAllBytes(expPath));
        final JsonNode params = root.get(FIELD_PARAMETERS);
        if (params == null || !params.isArray()) {
            return;
        }
        for (JsonNode entry : params) {
            final String id = textOrNull(entry.get(FIELD_ID));
            if (id != null && !id.isBlank()) {
                outParamIds.add(id);
            }
        }
    }

    private static String textOrNull(final JsonNode node) {
        return node != null && node.isTextual() ? node.asText() : null;
    }
}
