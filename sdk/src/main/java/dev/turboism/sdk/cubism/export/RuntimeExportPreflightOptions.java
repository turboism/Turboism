package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable configuration for a zero-side-effect {@link RuntimeExportPreflightEngine} evaluation.
 *
 * @param targetFormat optional target MOC3 format override; when empty, resolved from model or host
 * @param stages explicit subset of stages to run; empty selects all stages in canonical order
 * @param maxFindings maximum number of issues retained in {@link RuntimeExportPreflightReport#issues()}
 * @param maxTotalTexturePixels maximum total pixel budget across all texture atlas pages
 * @param maxTextureDimension maximum permitted width or height per texture atlas page
 * @param runInMemoryMocTrial whether to execute an optional in-memory {@code exportMoc} and Core inspection trial
 * @param mocExportSettings optional explicit MOC export settings for trial export and display-info checks
 * @param animationSettings optional explicit runtime animation settings (expressions, pose groups, user data, fade)
 * @param sceneGuid optional specific animation scene GUID to inspect; empty inspects available scenes up to bound
 * @param includePhysics whether physics3 checks are enabled
 * @param includeExpressions whether exp3 checks are enabled
 * @param includePose whether pose3 checks are enabled
 * @param includeUserData whether userdata3 checks are enabled
 * @param includeHitAreas whether model3 hit-area checks are enabled
 * @param includeDisplayInfo whether cdi3 display-info checks are enabled
 * @param checkLoopContinuity whether to enforce loop seam value and tangent continuity checks even when {@link dev.turboism.sdk.cubism.model.AnimationScene#loopMotion()} is {@code false}
 */
@CubismEditor
public record RuntimeExportPreflightOptions(
        Optional<CubismMocFormat> targetFormat,
        Set<RuntimeExportPreflightStage> stages,
        int maxFindings,
        long maxTotalTexturePixels,
        int maxTextureDimension,
        boolean runInMemoryMocTrial,
        Optional<CubismMocExportSettings> mocExportSettings,
        Optional<RuntimeAnimationExportSettings> animationSettings,
        Optional<String> sceneGuid,
        boolean includePhysics,
        boolean includeExpressions,
        boolean includePose,
        boolean includeUserData,
        boolean includeHitAreas,
        boolean includeDisplayInfo,
        boolean checkLoopContinuity) {

    /** Default issue retention cap matching bounded MCP diagnostics. */
    public static final int DEFAULT_MAX_FINDINGS = 100;
    /** Maximum permitted issue retention cap. */
    public static final int MAX_FINDINGS_LIMIT = 500;
    /** Default per-atlas dimension limit (8192 px). */
    public static final int DEFAULT_MAX_TEXTURE_DIMENSION = 8192;
    /** Default total pixel budget across all atlas pages. */
    public static final long DEFAULT_MAX_TOTAL_TEXTURE_PIXELS = CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS;

    /**
     * Validates bounds and defensively copies collections and optionals.
     *
     * @param targetFormat optional target MOC3 format override
     * @param stages explicit subset of stages to run
     * @param maxFindings maximum number of issues retained
     * @param maxTotalTexturePixels maximum total pixel budget across all texture atlas pages
     * @param maxTextureDimension maximum permitted width or height per texture atlas page
     * @param runInMemoryMocTrial whether to execute an optional in-memory MOC trial
     * @param mocExportSettings optional explicit MOC export settings
     * @param animationSettings optional explicit runtime animation settings
     * @param sceneGuid optional specific animation scene GUID
     * @param includePhysics whether physics3 checks are enabled
     * @param includeExpressions whether exp3 checks are enabled
     * @param includePose whether pose3 checks are enabled
     * @param includeUserData whether userdata3 checks are enabled
     * @param includeHitAreas whether model3 hit-area checks are enabled
     * @param includeDisplayInfo whether cdi3 display-info checks are enabled
     * @param checkLoopContinuity whether to force loop seam continuity checks on all inspected scenes
     */
    public RuntimeExportPreflightOptions {
        targetFormat = targetFormat == null ? Optional.empty() : targetFormat;
        stages = stages == null || stages.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(stages));
        if (maxFindings < 1 || maxFindings > MAX_FINDINGS_LIMIT) {
            throw new IllegalArgumentException(
                    "maxFindings must be between 1 and " + MAX_FINDINGS_LIMIT + ", got " + maxFindings);
        }
        if (maxTotalTexturePixels < 1L) {
            throw new IllegalArgumentException("maxTotalTexturePixels must be positive");
        }
        if (maxTextureDimension < 1) {
            throw new IllegalArgumentException("maxTextureDimension must be positive");
        }
        mocExportSettings = mocExportSettings == null ? Optional.empty() : mocExportSettings;
        animationSettings = animationSettings == null ? Optional.empty() : animationSettings;
        sceneGuid = sceneGuid == null || sceneGuid.map(String::isBlank).orElse(true)
                ? Optional.empty()
                : sceneGuid.map(String::trim);
    }

    /**
     * Backward-compatible constructor defaulting {@code checkLoopContinuity} to {@code false}
     * (loop seam checks still run automatically for scenes with {@code loopMotion() == true}).
     *
     * @param targetFormat optional target MOC3 format override
     * @param stages explicit subset of stages to run
     * @param maxFindings maximum number of issues retained
     * @param maxTotalTexturePixels maximum total pixel budget across all texture atlas pages
     * @param maxTextureDimension maximum permitted width or height per texture atlas page
     * @param runInMemoryMocTrial whether to execute an optional in-memory MOC trial
     * @param mocExportSettings optional explicit MOC export settings
     * @param animationSettings optional explicit runtime animation settings
     * @param sceneGuid optional specific animation scene GUID
     * @param includePhysics whether physics3 checks are enabled
     * @param includeExpressions whether exp3 checks are enabled
     * @param includePose whether pose3 checks are enabled
     * @param includeUserData whether userdata3 checks are enabled
     * @param includeHitAreas whether model3 hit-area checks are enabled
     * @param includeDisplayInfo whether cdi3 display-info checks are enabled
     */
    public RuntimeExportPreflightOptions(
            final Optional<CubismMocFormat> targetFormat,
            final Set<RuntimeExportPreflightStage> stages,
            final int maxFindings,
            final long maxTotalTexturePixels,
            final int maxTextureDimension,
            final boolean runInMemoryMocTrial,
            final Optional<CubismMocExportSettings> mocExportSettings,
            final Optional<RuntimeAnimationExportSettings> animationSettings,
            final Optional<String> sceneGuid,
            final boolean includePhysics,
            final boolean includeExpressions,
            final boolean includePose,
            final boolean includeUserData,
            final boolean includeHitAreas,
            final boolean includeDisplayInfo) {
        this(
                targetFormat,
                stages,
                maxFindings,
                maxTotalTexturePixels,
                maxTextureDimension,
                runInMemoryMocTrial,
                mocExportSettings,
                animationSettings,
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                false);
    }

    /**
     * Returns default options covering all 10 preflight stages with standard Cubism budgets and
     * without an in-memory MOC trial export.
     *
     * @return default preflight options
     */
    public static RuntimeExportPreflightOptions defaults() {
        return new RuntimeExportPreflightOptions(
                Optional.empty(),
                Set.of(),
                DEFAULT_MAX_FINDINGS,
                DEFAULT_MAX_TOTAL_TEXTURE_PIXELS,
                DEFAULT_MAX_TEXTURE_DIMENSION,
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                true,
                true,
                true,
                true,
                true,
                true,
                false);
    }

    /**
     * Returns a copy of these options with an explicit target format override.
     *
     * @param format optional target format
     * @return updated options
     */
    public RuntimeExportPreflightOptions withTargetFormat(final Optional<CubismMocFormat> format) {
        return new RuntimeExportPreflightOptions(
                Objects.requireNonNull(format, "format"),
                stages,
                maxFindings,
                maxTotalTexturePixels,
                maxTextureDimension,
                runInMemoryMocTrial,
                mocExportSettings,
                animationSettings,
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                checkLoopContinuity);
    }

    /**
     * Returns a copy of these options with an explicit stage subset.
     *
     * @param selectedStages stages to run (empty runs all stages)
     * @return updated options
     */
    public RuntimeExportPreflightOptions withStages(final Set<RuntimeExportPreflightStage> selectedStages) {
        return new RuntimeExportPreflightOptions(
                targetFormat,
                selectedStages == null ? Set.of() : selectedStages,
                maxFindings,
                maxTotalTexturePixels,
                maxTextureDimension,
                runInMemoryMocTrial,
                mocExportSettings,
                animationSettings,
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                checkLoopContinuity);
    }

    /**
     * Returns a copy of these options with an explicit in-memory MOC trial flag.
     *
     * @param trial whether to run the in-memory MOC export and Core consistency trial
     * @return updated options
     */
    public RuntimeExportPreflightOptions withRunInMemoryMocTrial(final boolean trial) {
        return new RuntimeExportPreflightOptions(
                targetFormat,
                stages,
                maxFindings,
                maxTotalTexturePixels,
                maxTextureDimension,
                trial,
                mocExportSettings,
                animationSettings,
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                checkLoopContinuity);
    }

    /**
     * Returns a copy of these options with an explicit issue cap.
     *
     * @param limit maximum retained issues ({@code 1..500})
     * @return updated options
     */
    public RuntimeExportPreflightOptions withMaxFindings(final int limit) {
        return new RuntimeExportPreflightOptions(
                targetFormat,
                stages,
                limit,
                maxTotalTexturePixels,
                maxTextureDimension,
                runInMemoryMocTrial,
                mocExportSettings,
                animationSettings,
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                checkLoopContinuity);
    }

    /**
     * Returns a copy of these options with an explicit loop seam continuity check override.
     *
     * @param checkLoop {@code true} to run loop seam value and tangent continuity checks even on scenes with {@code loopMotion() == false}
     * @return updated options
     */
    public RuntimeExportPreflightOptions withCheckLoopContinuity(final boolean checkLoop) {
        return new RuntimeExportPreflightOptions(
                targetFormat,
                stages,
                maxFindings,
                maxTotalTexturePixels,
                maxTextureDimension,
                runInMemoryMocTrial,
                mocExportSettings,
                animationSettings,
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                checkLoop);
    }

    /**
     * Returns whether {@code stage} is selected for execution.
     *
     * @param stage candidate stage
     * @return {@code true} if the stage should run
     */
    public boolean includesStage(final RuntimeExportPreflightStage stage) {
        Objects.requireNonNull(stage, "stage");
        return stages.isEmpty() || stages.contains(stage);
    }
}
