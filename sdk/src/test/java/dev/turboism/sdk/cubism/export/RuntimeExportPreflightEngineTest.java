package dev.turboism.sdk.cubism.export;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.core.CoreCapabilities;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocData;
import dev.turboism.sdk.cubism.core.MocInfo;
import dev.turboism.sdk.cubism.core.MocInspector;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RuntimeExportPreflightEngineTest {

    @Test
    void cleanModelProducesReadyReportAcrossAllTenStages() {
        final Fixture fixture = Fixture.clean();
        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(fixture.cleanScene()),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-clean",
                RuntimeExportPreflightOptions.defaults(),
                () -> false);

        assertEquals(RuntimeExportPreflightDecision.READY, report.decision(), "Unexpected issues: " + report.issues());
        assertTrue(report.isReady());
        assertEquals(CubismMocFormat.V5_03_00, report.targetFormat());
        assertEquals("snap-clean", report.sourceSnapshotId());
        assertEquals(10, report.stages().size());
        assertEquals(
                List.of(RuntimeExportPreflightStage.values()),
                report.stages().stream()
                        .map(RuntimeExportPreflightStageSummary::stage)
                        .toList());
        assertEquals(0, report.errorCount());
        assertFalse(report.truncated());
        assertTrue(report.isLossless());
        assertTrue(report.fidelityLosses().isEmpty());
        assertTrue(report.stages().stream()
                .allMatch(s -> s.status() == RuntimeExportPreflightStageStatus.PASSED
                        || s.status() == RuntimeExportPreflightStageStatus.SKIPPED));
    }

    @Test
    void crossVersionCapabilityMatrixEvaluatesAllSixFormatsAccurately() {
        final Fixture fixture = Fixture.clean();
        fixture.parameters.add(fakeRichParameter("ParamAngleY", "Angle Y", ParameterType.NORMAL, false));
        fixture.parameters.add(fakeRichParameter("ParamAngleZ", "Angle Z", ParameterType.NORMAL, false));
        fixture.parameters.add(fakeRichParameter("ParamBlendSmile", "Blend Smile", ParameterType.BLEND_SHAPE, false));
        fixture.parameters.add(fakeRichParameter("ParamRepeatWave", "Repeat Wave", ParameterType.NORMAL, true));

        final List<String> fourParams = List.of("ParamAngleX", "ParamAngleY", "ParamAngleZ", "ParamBlendSmile");
        fixture.drawables.add(fakeRichDrawable(
                "ArtMeshAdv",
                "Advanced Mesh",
                BlendMode.ADVANCED,
                new Color(0.8f, 0.6f, 0.5f, 1.0f),
                new Color(0.2f, 0.1f, 0.0f, 1.0f),
                true,
                fourParams));
        fixture.deformers.add(fakeRichDeformer(
                "DeformerTint",
                "Tint Deformer",
                new Color(0.5f, 0.5f, 0.5f, 1.0f),
                new Color(0.0f, 0.3f, 0.1f, 1.0f),
                fourParams));
        fixture.artPaths.add(fakeArtPath("ArtPathStroke", "Hair Stroke"));
        fixture.parts.add(fakePart("PartMask", "Mask Part", List.of("ArtMesh0")));
        fixture.aliases.add(fakeAlias("AliasBlink", "Blink Alias"));

        final CubismModel model = fixture.buildModel();

        // V5_03_00: lossless with zero degradation entries
        final RuntimeExportPreflightReport v53 = evaluateForFormat(model, CubismMocFormat.V5_03_00, 100);
        assertTrue(v53.isLossless(), "Unexpected V5_03_00 losses: " + v53.fidelityLosses());
        assertEquals(0, v53.fidelitySummary().totalLossCount());
        assertTrue(v53.fidelityLosses().isEmpty());

        // V5_00_00: ADVANCED_BLEND_MODE (APPROXIMATED), MODEL_ALIAS (DROPPED), PART_CLIPPING_MASK (DROPPED)
        final RuntimeExportPreflightReport v50 = evaluateForFormat(model, CubismMocFormat.V5_00_00, 100);
        assertFalse(v50.isLossless());
        assertEquals(3, v50.fidelitySummary().totalLossCount());
        assertEquals(0, v50.fidelitySummary().bakedCount());
        assertEquals(1, v50.fidelitySummary().approximatedCount());
        assertEquals(2, v50.fidelitySummary().droppedCount());
        assertHasLoss(
                v50.fidelityLosses(),
                "ArtMeshAdv",
                MocTargetCapabilityMatrix.FEATURE_ADVANCED_BLEND_MODE,
                RuntimeExportFidelityHandling.APPROXIMATED);
        assertHasLoss(
                v50.fidelityLosses(),
                "AliasBlink",
                MocTargetCapabilityMatrix.FEATURE_MODEL_ALIAS,
                RuntimeExportFidelityHandling.DROPPED);
        assertHasLoss(
                v50.fidelityLosses(),
                "PartMask",
                MocTargetCapabilityMatrix.FEATURE_PART_CLIPPING_MASK,
                RuntimeExportFidelityHandling.DROPPED);

        // V4_02_00: adds BLEND_SHAPE (DROPPED) and ART_PATH (BAKED)
        final RuntimeExportPreflightReport v42 = evaluateForFormat(model, CubismMocFormat.V4_02_00, 100);
        assertEquals(5, v42.fidelitySummary().totalLossCount());
        assertEquals(1, v42.fidelitySummary().bakedCount());
        assertEquals(1, v42.fidelitySummary().approximatedCount());
        assertEquals(3, v42.fidelitySummary().droppedCount());
        assertHasLoss(
                v42.fidelityLosses(),
                "ParamBlendSmile",
                MocTargetCapabilityMatrix.FEATURE_BLEND_SHAPE,
                RuntimeExportFidelityHandling.DROPPED);
        assertHasLoss(
                v42.fidelityLosses(),
                "ArtPathStroke",
                MocTargetCapabilityMatrix.FEATURE_ART_PATH,
                RuntimeExportFidelityHandling.BAKED);

        // V4_00_00: adds MULTIPLY_COLOR and SCREEN_COLOR on ArtMeshAdv & DeformerTint
        final RuntimeExportPreflightReport v40 = evaluateForFormat(model, CubismMocFormat.V4_00_00, 100);
        assertEquals(9, v40.fidelitySummary().totalLossCount());
        assertEquals(1, v40.fidelitySummary().bakedCount());
        assertEquals(1, v40.fidelitySummary().approximatedCount());
        assertEquals(7, v40.fidelitySummary().droppedCount());
        assertHasLoss(
                v40.fidelityLosses(),
                "ArtMeshAdv",
                MocTargetCapabilityMatrix.FEATURE_MULTIPLY_COLOR,
                RuntimeExportFidelityHandling.DROPPED);
        assertHasLoss(
                v40.fidelityLosses(),
                "ArtMeshAdv",
                MocTargetCapabilityMatrix.FEATURE_SCREEN_COLOR,
                RuntimeExportFidelityHandling.DROPPED);
        assertHasLoss(
                v40.fidelityLosses(),
                "DeformerTint",
                MocTargetCapabilityMatrix.FEATURE_MULTIPLY_COLOR,
                RuntimeExportFidelityHandling.DROPPED);
        assertHasLoss(
                v40.fidelityLosses(),
                "DeformerTint",
                MocTargetCapabilityMatrix.FEATURE_SCREEN_COLOR,
                RuntimeExportFidelityHandling.DROPPED);

        // V3_03_00: adds INVERTED_MASK (DROPPED) and PARAMETER_REPEAT (DROPPED)
        final RuntimeExportPreflightReport v33 = evaluateForFormat(model, CubismMocFormat.V3_03_00, 100);
        assertEquals(11, v33.fidelitySummary().totalLossCount());
        assertEquals(1, v33.fidelitySummary().bakedCount());
        assertEquals(1, v33.fidelitySummary().approximatedCount());
        assertEquals(9, v33.fidelitySummary().droppedCount());
        assertHasLoss(
                v33.fidelityLosses(),
                "ArtMeshAdv",
                MocTargetCapabilityMatrix.FEATURE_INVERTED_MASK,
                RuntimeExportFidelityHandling.DROPPED);
        assertHasLoss(
                v33.fidelityLosses(),
                "ParamRepeatWave",
                MocTargetCapabilityMatrix.FEATURE_PARAMETER_REPEAT,
                RuntimeExportFidelityHandling.DROPPED);

        // V3_00_00: adds EXCESS_PARAMETER_BINDINGS (APPROXIMATED) on ArtMeshAdv & DeformerTint
        final RuntimeExportPreflightReport v30 = evaluateForFormat(model, CubismMocFormat.V3_00_00, 100);
        assertEquals(13, v30.fidelitySummary().totalLossCount());
        assertEquals(1, v30.fidelitySummary().bakedCount());
        assertEquals(3, v30.fidelitySummary().approximatedCount());
        assertEquals(9, v30.fidelitySummary().droppedCount());
        assertHasLoss(
                v30.fidelityLosses(),
                "ArtMeshAdv",
                MocTargetCapabilityMatrix.FEATURE_EXCESS_PARAMETER_BINDINGS,
                RuntimeExportFidelityHandling.APPROXIMATED);
        assertHasLoss(
                v30.fidelityLosses(),
                "DeformerTint",
                MocTargetCapabilityMatrix.FEATURE_EXCESS_PARAMETER_BINDINGS,
                RuntimeExportFidelityHandling.APPROXIMATED);

        // Deterministic truncation via maxFindings
        final RuntimeExportPreflightReport truncated = evaluateForFormat(model, CubismMocFormat.V3_00_00, 2);
        assertEquals(2, truncated.fidelityLosses().size());
        assertTrue(truncated.fidelitySummary().truncated());
        assertEquals(13, truncated.fidelitySummary().totalLossCount());
        assertEquals(v30.fidelityLosses().subList(0, 2), truncated.fidelityLosses());

        // Standalone scanFidelity matches evaluate() and opens/closes ReadScope
        final int beforeScopes = fixture.openReadScopeCalls.get();
        final RuntimeExportFidelityReport standalone =
                RuntimeExportPreflightEngine.scanFidelity(model, CubismMocFormat.V4_02_00, () -> false);
        assertEquals(beforeScopes + 1, fixture.openReadScopeCalls.get());
        assertEquals(fixture.openReadScopeCalls.get(), fixture.closeReadScopeCalls.get());
        assertEquals(v42.fidelityLosses(), standalone.losses());
        assertEquals(v42.fidelitySummary(), standalone.summary());
    }

    private static RuntimeExportPreflightReport evaluateForFormat(
            final CubismModel model, final CubismMocFormat targetFormat, final int maxFindings) {
        final RuntimeExportPreflightOptions opts = RuntimeExportPreflightOptions.defaults()
                .withTargetFormat(Optional.of(targetFormat))
                .withStages(Set.of(RuntimeExportPreflightStage.MOC3))
                .withMaxFindings(maxFindings);
        return RuntimeExportPreflightEngine.evaluate(
                model,
                List.of(),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-" + targetFormat.name(),
                opts,
                () -> false);
    }

    private static void assertHasLoss(
            final List<RuntimeExportFidelityLoss> losses,
            final String objectId,
            final String feature,
            final RuntimeExportFidelityHandling handling) {
        assertTrue(
                losses.stream()
                        .anyMatch(l -> objectId.equals(l.objectId())
                                && feature.equals(l.feature())
                                && handling == l.handling()),
                "Expected fidelity loss (" + objectId + ", " + feature + ", " + handling + ") in " + losses);
    }

    private static Parameter fakeRichParameter(
            final String id, final String name, final ParameterType type, final boolean repeat) {
        return proxy(Parameter.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ParameterId(id);
            case "name" -> Optional.of(name);
            case "getMinimumValue" -> 0.0f;
            case "getMaximumValue" -> 1.0f;
            case "getDefaultValue" -> 0.0f;
            case "type" -> type;
            case "repeat" -> Optional.of(repeat);
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static Drawable fakeRichDrawable(
            final String id,
            final String name,
            final BlendMode blendMode,
            final Color multiplyColor,
            final Color screenColor,
            final boolean invertedMask,
            final List<String> paramIds) {
        return proxy(Drawable.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ArtMeshId(id);
            case "name" -> name;
            case "blendMode" -> blendMode;
            case "multiplyColor" -> multiplyColor;
            case "screenColor" -> screenColor;
            case "invertedMask" -> invertedMask;
            case "maskIds" -> List.of();
            case "parameterIds" -> paramIds.stream().map(ParameterId::new).toList();
            case "userData" -> "";
            case "parentDeformerId" -> Optional.<DeformerId>empty();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static Deformer fakeRichDeformer(
            final String id,
            final String name,
            final Color multiplyColor,
            final Color screenColor,
            final List<String> paramIds) {
        return proxy(Deformer.class, (m, a) -> switch (m.getName()) {
            case "id" -> new DeformerId(id);
            case "name" -> name;
            case "multiplyColor" -> multiplyColor;
            case "screenColor" -> screenColor;
            case "parameterIds" -> paramIds.stream().map(ParameterId::new).toList();
            case "parentDeformerId" -> Optional.<DeformerId>empty();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static ArtPath fakeArtPath(final String id, final String name) {
        return proxy(ArtPath.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ArtPathId(id);
            case "name" -> name;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    @Test
    void detectsMoc3TargetVersionMismatchAndDuplicateIds() {
        final Fixture fixture = Fixture.clean();
        fixture.drawables.add(fakeDrawable("ArtMesh0", "Duplicate Mesh", List.of(), List.of("ParamAngleX"), ""));
        fixture.drawables.add(fakeDrawable("Bad Id!", "Bad Id Mesh", List.of(), List.of("MissingParam"), ""));
        fixture.aliases.add(fakeAlias("Alias0", "BlinkAlias"));
        fixture.parts.add(fakePart("PartMask", "Mask Part", List.of("ArtMesh0")));

        final RuntimeExportPreflightOptions opts =
                RuntimeExportPreflightOptions.defaults().withTargetFormat(Optional.of(CubismMocFormat.V5_00_00));

        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-moc3",
                opts,
                () -> false);

        assertEquals(RuntimeExportPreflightDecision.BLOCKED, report.decision());
        final List<String> codes =
                report.issues().stream().map(RuntimeExportPreflightIssue::code).toList();
        assertTrue(codes.contains("MOC3_DUPLICATE_RUNTIME_ID"), "Expected duplicate ID error, got: " + codes);
        assertTrue(codes.contains("MOC3_INVALID_RUNTIME_ID"), "Expected invalid ID error, got: " + codes);
        assertTrue(
                codes.contains("MOC3_UNRESOLVED_PARAMETER_BINDING"), "Expected unresolved param error, got: " + codes);
        assertTrue(
                codes.contains("MOC3_FEATURE_REQUIRES_V5_03_00"), "Expected v5.3 feature target error, got: " + codes);
    }

    @Test
    void directModelEvaluateOverloadActivatesReadScopeAndReportsPartMaskErrorsForOlderTargets() {
        for (final CubismMocFormat targetFormat : List.of(CubismMocFormat.V5_00_00, CubismMocFormat.V4_02_00)) {
            final Fixture fixture = Fixture.clean();
            fixture.parts.add(fakePart("PartMask", "Mask Part", List.of("ArtMesh0")));

            final RuntimeExportPreflightOptions opts =
                    RuntimeExportPreflightOptions.defaults().withTargetFormat(Optional.of(targetFormat));

            final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                    fixture.buildModel(),
                    List.of(),
                    CoreRuntimeInfo.unavailable(),
                    PhysicsSimulatorService.unavailable(),
                    NativeExpressionPoseService.unavailable(),
                    OwHitAreaService.unavailable(),
                    "5.3.05",
                    "snap-direct-" + targetFormat.name(),
                    opts,
                    () -> false);

            assertEquals(1, fixture.openReadScopeCalls.get(), "Direct evaluate must open ReadScope");
            assertEquals(1, fixture.closeReadScopeCalls.get(), "Direct evaluate must close ReadScope");
            assertEquals(RuntimeExportPreflightDecision.BLOCKED, report.decision());
            assertTrue(
                    report.issues().stream()
                            .anyMatch(i -> "MOC3_FEATURE_REQUIRES_V5_03_00".equals(i.code())
                                    && "PartMask".equals(i.objectId())),
                    "Expected MOC3_FEATURE_REQUIRES_V5_03_00 for PartMask under " + targetFormat + ", got: "
                            + report.issues());
        }
    }

    @Test
    void detectsMissingAtlasAndOversizedTextureBudget() {
        final Fixture emptyAtlasFixture = Fixture.clean();
        emptyAtlasFixture.atlases.clear();
        final RuntimeExportPreflightReport missingReport = RuntimeExportPreflightEngine.evaluate(
                emptyAtlasFixture.buildModel(),
                List.of(),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-tex-missing",
                RuntimeExportPreflightOptions.defaults(),
                () -> false);
        assertEquals(RuntimeExportPreflightDecision.BLOCKED, missingReport.decision());
        assertTrue(missingReport.issues().stream().anyMatch(i -> "TEXTURES_ATLAS_MISSING".equals(i.code())));

        final Fixture oversizedFixture = Fixture.clean();
        oversizedFixture.atlases.clear();
        oversizedFixture.atlases.add(fakeAtlas(0, "Atlas0", 8192, 8192, false));
        final RuntimeExportPreflightOptions strictBudget = new RuntimeExportPreflightOptions(
                Optional.empty(),
                Set.of(),
                RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                16_777_216L,
                4096,
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                true,
                true,
                true,
                true,
                true,
                true);
        final RuntimeExportPreflightReport oversizedReport = RuntimeExportPreflightEngine.evaluate(
                oversizedFixture.buildModel(),
                List.of(),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-tex-oversize",
                strictBudget,
                () -> false);
        assertEquals(RuntimeExportPreflightDecision.BLOCKED, oversizedReport.decision());
        final List<String> codes = oversizedReport.issues().stream()
                .map(RuntimeExportPreflightIssue::code)
                .toList();
        assertTrue(codes.contains("TEXTURES_ATLAS_DIMENSION_EXCEEDED"), "Got: " + codes);
        assertTrue(codes.contains("TEXTURES_PIXEL_BUDGET_EXCEEDED"), "Got: " + codes);
    }

    @Test
    void detectsAnimationExpressionPoseUserDataFadeIssues() {
        final Fixture fixture = Fixture.clean();
        final AnimationScene brokenScene = fakeScene(
                "scene-broken",
                "BrokenScene",
                0.0,
                List.of(fakeTrack(
                        "track-1",
                        "ParamTrack",
                        AnimationTrackKind.LIVE2D_MODEL,
                        List.of(fakeAttr(
                                "UnknownParam",
                                "UnknownParam",
                                Optional.of(new ParameterId("UnknownParam")),
                                List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(10, 5.0)))))));

        final RuntimeAnimationExportSettings animSettings = new RuntimeAnimationExportSettings(
                "Idle",
                Set.of(RuntimeAnimationAssetKind.values()),
                0.2,
                0.2,
                List.of(new RuntimeAnimationExportSettings.ExpressionParameter("MissingExpParam", 1.0, "Add")),
                List.of(List.of(
                        new RuntimeAnimationExportSettings.PosePart("MissingPart", List.of("MissingLink")),
                        new RuntimeAnimationExportSettings.PosePart("PartBody", List.of()),
                        new RuntimeAnimationExportSettings.PosePart("PartBody", List.of()))),
                List.of(new RuntimeAnimationExportSettings.UserDataEntry("ArtMesh", "MissingArtMesh", "tag")),
                true,
                Map.of("MissingFadeParam", 0.5),
                Map.of(),
                List.of());

        final RuntimeExportPreflightOptions opts = new RuntimeExportPreflightOptions(
                Optional.empty(),
                Set.of(),
                RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TOTAL_TEXTURE_PIXELS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION,
                false,
                Optional.empty(),
                Optional.of(animSettings),
                Optional.empty(),
                true,
                true,
                true,
                true,
                true,
                true);

        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(brokenScene),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-anim-broken",
                opts,
                () -> false);

        assertEquals(RuntimeExportPreflightDecision.BLOCKED, report.decision());
        final List<String> codes =
                report.issues().stream().map(RuntimeExportPreflightIssue::code).toList();
        assertTrue(codes.contains("MOTION3_INVALID_FPS"), "Got: " + codes);
        assertTrue(codes.contains("MOTION3_UNRESOLVED_PARAMETER_REF"), "Got: " + codes);
        assertTrue(codes.contains("EXP3_UNRESOLVED_PARAMETER_REF"), "Got: " + codes);
        assertTrue(codes.contains("POSE3_UNRESOLVED_PART_REF"), "Got: " + codes);
        assertTrue(codes.contains("POSE3_UNRESOLVED_LINK_PART_REF"), "Got: " + codes);
        assertTrue(codes.contains("POSE3_DUPLICATE_PART_IN_GROUPS"), "Got: " + codes);
        assertTrue(codes.contains("USERDATA3_UNRESOLVED_TARGET_REF"), "Got: " + codes);
        assertTrue(codes.contains("FADE_UNRESOLVED_PARAMETER_REF"), "Got: " + codes);
    }

    @Test
    void detectsCdi3Model3AndPhysics3BrokenReferences() {
        final Fixture fixture = Fixture.clean();
        fixture.parameterGroups.add(fakeParamGroup("Group0", "Head", List.of("NonExistentParam")));
        fixture.effectGroups = fakeEffectGroups(List.of("NonExistentEyeBlink"), List.of("ParamAngleX"));
        fixture.drawables.add(fakeDrawable("ArtMeshBadClip", "BadClip", List.of("MissingClipMask"), List.of(), ""));

        final PhysicsSettingsSource badSource = fakePhysicsSource(
                "PhysicsSetting1",
                "Hair",
                List.of(new PhysicsSettings.InputBinding(
                        new ParameterId("MissingInputParam"), "Angle", 100.0f, false, 1.0f, 1.0f, 1.0f)),
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("MissingOutputParam"), 5, "Angle", 100.0f, false, 1.0f, 1.0f, 1.0f)),
                List.of(
                        new PhysicsSettings.PendulumVertex(0.0f, 0.0f, 1.0f, 1.0f, 1.0f, 0.0f),
                        new PhysicsSettings.PendulumVertex(0.0f, 10.0f, 1.0f, 1.0f, 1.0f, 10.0f)));
        fixture.physicsSettings = fakePhysicsSettings(30, List.of(badSource));

        final RuntimeExportPreflightOptions cdiOpts = new RuntimeExportPreflightOptions(
                Optional.empty(),
                Set.of(),
                RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TOTAL_TEXTURE_PIXELS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION,
                false,
                Optional.of(new CubismMocExportSettings(0f, 0f, 1000f, true, false, true, false, true, true)),
                Optional.empty(),
                Optional.empty(),
                true,
                true,
                true,
                true,
                true,
                true);

        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.04",
                "snap-physics",
                cdiOpts,
                () -> false);

        assertEquals(RuntimeExportPreflightDecision.BLOCKED, report.decision());
        final List<String> codes =
                report.issues().stream().map(RuntimeExportPreflightIssue::code).toList();
        assertTrue(codes.contains("CDI3_UNRESOLVED_GROUP_PARAMETER"), "Got: " + codes);
        assertTrue(codes.contains("CDI3_ARTMESH_DISPLAY_INFO_UNSUPPORTED"), "Got: " + codes);
        assertTrue(codes.contains("MODEL3_UNRESOLVED_EFFECT_GROUP_PARAMETER"), "Got: " + codes);
        assertTrue(codes.contains("MODEL3_UNRESOLVED_CLIP_MASK_REF"), "Got: " + codes);
        assertTrue(codes.contains("PHYSICS3_UNRESOLVED_INPUT_PARAMETER"), "Got: " + codes);
        assertTrue(codes.contains("PHYSICS3_UNRESOLVED_OUTPUT_PARAMETER"), "Got: " + codes);
        assertTrue(codes.contains("PHYSICS3_OUTPUT_VERTEX_OUT_OF_RANGE"), "Got: " + codes);
    }

    @Test
    void optionalInMemoryMocTrialInvokesExportMocAndMocInspectorWithoutSideEffects() {
        final Fixture fixture = Fixture.clean();
        final AtomicInteger exportCalls = new AtomicInteger();
        fixture.mocExportHandler = settings -> {
            exportCalls.incrementAndGet();
            final byte[] validHeaderMoc = new byte[64];
            validHeaderMoc[0] = 'M';
            validHeaderMoc[1] = 'O';
            validHeaderMoc[2] = 'C';
            validHeaderMoc[3] = '3';
            return new CubismMocExport(
                    validHeaderMoc, List.of(new CubismExportTexture(1, 1, new int[] {0xFFFFFFFF})), settings);
        };

        final CoreRuntimeInfo inconsistentCore = fakeCoreRuntime(MocConsistency.INCONSISTENT);
        final RuntimeExportPreflightOptions opts =
                RuntimeExportPreflightOptions.defaults().withRunInMemoryMocTrial(true);

        final RuntimeExportPreflightReport failedTrial = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(),
                inconsistentCore,
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-trial-fail",
                opts,
                () -> false);

        assertEquals(1, exportCalls.get());
        assertEquals(RuntimeExportPreflightDecision.BLOCKED, failedTrial.decision());
        assertTrue(failedTrial.issues().stream().anyMatch(i -> "MOC3_CORE_INCONSISTENT".equals(i.code())));

        final CoreRuntimeInfo consistentCore = fakeCoreRuntime(MocConsistency.CONSISTENT);
        final RuntimeExportPreflightReport passedTrial = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(),
                consistentCore,
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-trial-pass",
                opts,
                () -> false);

        assertEquals(2, exportCalls.get());
        assertEquals(RuntimeExportPreflightDecision.READY, passedTrial.decision());
    }

    @Test
    void enforcesMaxFindingsTruncationAndCooperativeCancellation() {
        final Fixture fixture = Fixture.clean();
        for (int i = 0; i < 15; i++) {
            fixture.drawables.add(fakeDrawable("Bad Mesh " + i, "Bad " + i, List.of(), List.of("Missing" + i), ""));
        }

        final RuntimeExportPreflightOptions bounded =
                RuntimeExportPreflightOptions.defaults().withMaxFindings(5);

        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                List.of(),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-bounded",
                bounded,
                () -> false);

        assertEquals(5, report.issues().size());
        assertTrue(report.truncated());
        assertTrue(report.totalIssueCount() > 5);

        final AtomicBoolean cancelled = new AtomicBoolean(true);
        assertThrows(
                CancellationException.class,
                () -> RuntimeExportPreflightEngine.evaluate(
                        fixture.buildModel(),
                        List.of(),
                        CoreRuntimeInfo.unavailable(),
                        PhysicsSimulatorService.unavailable(),
                        NativeExpressionPoseService.unavailable(),
                        OwHitAreaService.unavailable(),
                        "5.3.05",
                        "snap-cancel",
                        RuntimeExportPreflightOptions.defaults(),
                        cancelled::get));
    }

    @Test
    void fullPreflightTraversesEachSceneTracksOnlyOnceAndPreservesMultiSceneIssueOrder() {
        final Fixture fixture = Fixture.clean();
        final List<AtomicInteger> sceneTracksCalls = new ArrayList<>();
        final List<AtomicInteger> trackChildrenCalls = new ArrayList<>();
        final List<AnimationScene> scenes = new ArrayList<>();

        // Scene 0: valid parameter + duplicate frame on ParamAngleX + track user data event
        final AtomicInteger s0Tracks = new AtomicInteger();
        final AtomicInteger t0Children = new AtomicInteger();
        sceneTracksCalls.add(s0Tracks);
        trackChildrenCalls.add(t0Children);
        final AnimationAttribute s0Attr = fakeAttr(
                "ParamAngleX",
                "Angle X",
                Optional.of(new ParameterId("ParamAngleX")),
                List.of(
                        AnimationKeyframe.scalar(0, 0.0),
                        AnimationKeyframe.scalar(10, 5.0),
                        AnimationKeyframe.scalar(10, 8.0)));
        final AnimationTrack s0Child =
                fakeTrack("t0-child", "Child0", AnimationTrackKind.LIVE2D_MODEL, List.of(s0Attr));
        final AnimationTrack s0Root = countingTrack("t0-root", List.of(), List.of(s0Child), t0Children);
        scenes.add(countingScene("scene-0", "Scene0", 30.0, List.of(s0Root), s0Tracks));

        // Scene 1: unresolved parameter ref + unresolved part ref in nested track
        final AtomicInteger s1Tracks = new AtomicInteger();
        final AtomicInteger t1Children = new AtomicInteger();
        sceneTracksCalls.add(s1Tracks);
        trackChildrenCalls.add(t1Children);
        final AnimationAttribute s1MissingParam = fakeAttr(
                "MissingParam1",
                "Missing Param 1",
                Optional.of(new ParameterId("MissingParam1")),
                List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(20, 1.0)));
        final AnimationAttribute s1MissingPart = proxy(AnimationAttribute.class, (m, a) -> switch (m.getName()) {
            case "id" -> "MissingPart1";
            case "name" -> "Missing Part 1";
            case "guid" -> "attr-part-1";
            case "effectId" -> "Part";
            case "parameterId" -> Optional.<ParameterId>empty();
            case "partId" -> Optional.of(new PartId("MissingPart1"));
            case "kind" -> AnimationAttributeKind.FLOAT;
            case "active", "editable" -> true;
            case "keyframes" -> List.of(AnimationKeyframe.scalar(0, 1.0));
            case "fadeInMillis", "fadeOutMillis" -> java.util.OptionalInt.empty();
            default -> throw new UnsupportedOperationException(m.getName());
        });
        final AnimationTrack s1Child = fakeTrack(
                "t1-child", "Child1", AnimationTrackKind.LIVE2D_MODEL, List.of(s1MissingParam, s1MissingPart));
        final AnimationTrack s1Root = countingTrack("t1-root", List.of(), List.of(s1Child), t1Children);
        scenes.add(countingScene("scene-1", "Scene1", 30.0, List.of(s1Root), s1Tracks));

        // Scene 2: clean scene
        final AtomicInteger s2Tracks = new AtomicInteger();
        final AtomicInteger t2Children = new AtomicInteger();
        sceneTracksCalls.add(s2Tracks);
        trackChildrenCalls.add(t2Children);
        final AnimationAttribute s2Attr = fakeAttr(
                "ParamAngleX",
                "Angle X",
                Optional.of(new ParameterId("ParamAngleX")),
                List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 15.0)));
        final AnimationTrack s2Root = countingTrack("t2-root", List.of(s2Attr), List.of(), t2Children);
        scenes.add(countingScene("scene-2", "Scene2", 30.0, List.of(s2Root), s2Tracks));

        final RuntimeAnimationExportSettings animSettings = new RuntimeAnimationExportSettings(
                "MultiScene",
                Set.of(RuntimeAnimationAssetKind.values()),
                0.25,
                0.5,
                List.of(),
                List.of(List.of(new RuntimeAnimationExportSettings.PosePart("PartBody", List.of()))),
                List.of(new RuntimeAnimationExportSettings.UserDataEntry("ArtMesh", "ArtMesh0", "ok")),
                true,
                Map.of("ParamAngleX", 0.2),
                Map.of("ParamAngleX", 0.3),
                List.of());
        final RuntimeExportPreflightOptions opts = new RuntimeExportPreflightOptions(
                Optional.empty(),
                Set.of(
                        RuntimeExportPreflightStage.MOTION3,
                        RuntimeExportPreflightStage.EXP3,
                        RuntimeExportPreflightStage.POSE3,
                        RuntimeExportPreflightStage.USERDATA3,
                        RuntimeExportPreflightStage.FADE),
                RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TOTAL_TEXTURE_PIXELS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION,
                false,
                Optional.empty(),
                Optional.of(animSettings),
                Optional.empty(),
                true,
                true,
                true,
                true,
                true,
                true);

        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                fixture.buildModel(),
                scenes,
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-single-pass",
                opts,
                () -> false);

        for (int i = 0; i < scenes.size(); i++) {
            assertEquals(1, sceneTracksCalls.get(i).get(), "Scene " + i + " tracks() must be traversed exactly once");
            assertEquals(
                    1, trackChildrenCalls.get(i).get(), "Scene " + i + " root track children() must be traversed once");
        }

        assertEquals(RuntimeExportPreflightDecision.BLOCKED, report.decision());
        assertEquals(
                List.of(
                        "MOTION3_CURVE_DUPLICATE_FRAME",
                        "MOTION3_UNRESOLVED_PARAMETER_REF",
                        "MOTION3_UNRESOLVED_PART_REF"),
                report.issues().stream().map(RuntimeExportPreflightIssue::code).toList());
        assertEquals(
                List.of("ParamAngleX", "MissingParam1", "MissingPart1"),
                report.issues().stream()
                        .map(RuntimeExportPreflightIssue::objectId)
                        .toList());
    }

    private static AnimationScene countingScene(
            final String guid,
            final String name,
            final double fps,
            final List<AnimationTrack> tracks,
            final AtomicInteger tracksCalls) {
        return proxy(AnimationScene.class, (m, a) -> switch (m.getName()) {
            case "guid" -> guid;
            case "name" -> name;
            case "fps", "framesPerSecond" -> fps;
            case "durationFrames", "frameCount", "endFrame" -> 60;
            case "startFrame" -> 0;
            case "playheadFrame" -> 0;
            case "isLoop", "loop", "loopMotion" -> false;
            case "defaultCurveType" -> AnimationCurveType.LINEAR;
            case "tracks" -> {
                tracksCalls.incrementAndGet();
                yield tracks;
            }
            case "markers", "userDataEvents" -> List.of();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static AnimationTrack countingTrack(
            final String guid,
            final List<AnimationAttribute> attrs,
            final List<AnimationTrack> children,
            final AtomicInteger childrenCalls) {
        return proxy(AnimationTrack.class, (m, a) -> switch (m.getName()) {
            case "guid" -> guid;
            case "name" -> guid;
            case "kind" -> AnimationTrackKind.GROUP;
            case "attributes" -> attrs;
            case "children" -> {
                childrenCalls.incrementAndGet();
                yield children;
            }
            case "userDataEvents" -> Map.of(5, "MarkerEvt");
            case "startFrame" -> 0;
            case "endFrame" -> 60;
            case "active", "editable", "visible" -> true;
            case "locked", "muted", "solo" -> false;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    @Test
    void motion3PreflightReportsLoopValueAndTangentDiscontinuitiesAndClearsWhenClosed() {
        final Fixture f = Fixture.clean();
        final List<AnimationKeyframe> unclosedBezier = List.of(
                AnimationKeyframe.scalar(
                        0,
                        0.0,
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        Optional.of(new dev.turboism.sdk.cubism.model.AnimationBezierHandle(10.0f, 12.0f, false))),
                AnimationKeyframe.scalar(
                        30,
                        15.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new dev.turboism.sdk.cubism.model.AnimationBezierHandle(20.0f, 15.0f, false)),
                        Optional.of(new dev.turboism.sdk.cubism.model.AnimationBezierHandle(40.0f, 15.0f, false))),
                AnimationKeyframe.scalar(
                        60,
                        5.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new dev.turboism.sdk.cubism.model.AnimationBezierHandle(50.0f, -3.0f, false)),
                        Optional.empty()));
        final AnimationScene nonLoopScene = fakeScene(
                "scene-nonloop",
                "NonLoop",
                30.0,
                List.of(fakeTrack(
                        "track-1",
                        "ModelTrack",
                        AnimationTrackKind.LIVE2D_MODEL,
                        List.of(fakeAttr(
                                "ParamAngleX",
                                "Angle X",
                                Optional.of(new ParameterId("ParamAngleX")),
                                unclosedBezier)))));
        final AnimationScene loopScene = proxy(AnimationScene.class, (m, a) -> switch (m.getName()) {
            case "loopMotion" -> true;
            case "durationFrames" -> 60;
            case "guid" -> "scene-loop";
            case "name" -> "LoopIdle";
            case "framesPerSecond" -> 30.0;
            case "startFrame" -> 0;
            case "tracks" -> nonLoopScene.tracks();
            case "markers", "userDataEvents" -> List.of();
            default -> throw new UnsupportedOperationException(m.getName());
        });

        // Non-looping scene with default options: no loop seam warnings
        final RuntimeExportPreflightReport defaultNonLoop = RuntimeExportPreflightEngine.evaluate(
                f.buildModel(),
                List.of(nonLoopScene),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-nonloop",
                RuntimeExportPreflightOptions.defaults().withStages(Set.of(RuntimeExportPreflightStage.MOTION3)),
                () -> false);
        assertTrue(defaultNonLoop.issues().stream().noneMatch(i -> i.code().startsWith("MOTION3_LOOP_")));

        // Non-looping scene with checkLoopContinuity=true: reports loop seam warnings
        final RuntimeExportPreflightReport optInNonLoop = RuntimeExportPreflightEngine.evaluate(
                f.buildModel(),
                List.of(nonLoopScene),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-optin",
                RuntimeExportPreflightOptions.defaults()
                        .withStages(Set.of(RuntimeExportPreflightStage.MOTION3))
                        .withCheckLoopContinuity(true),
                () -> false);
        assertTrue(optInNonLoop.issues().stream().anyMatch(i -> "MOTION3_LOOP_VALUE_DISCONTINUITY".equals(i.code())));

        // Looping scene: automatically reports value and tangent discontinuity warnings
        final RuntimeExportPreflightReport loopReport = RuntimeExportPreflightEngine.evaluate(
                f.buildModel(),
                List.of(loopScene),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-loop",
                RuntimeExportPreflightOptions.defaults().withStages(Set.of(RuntimeExportPreflightStage.MOTION3)),
                () -> false);
        assertTrue(loopReport.issues().stream()
                .anyMatch(i -> "MOTION3_LOOP_VALUE_DISCONTINUITY".equals(i.code())
                        && i.severity() == RuntimeExportPreflightSeverity.WARNING));
        assertTrue(loopReport.issues().stream()
                .anyMatch(i -> "MOTION3_LOOP_TANGENT_DISCONTINUITY".equals(i.code())
                        && i.severity() == RuntimeExportPreflightSeverity.WARNING));

        // After closing the loop with C1 tangents: both warnings clear to 0
        final var closure = dev.turboism.sdk.cubism.model.AnimationCurveTools.closeScalarLoop(
                unclosedBezier, 0, 60, dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.AVERAGE, true);
        final List<AnimationKeyframe> closedBezier = List.of(
                AnimationKeyframe.scalar(
                        0,
                        closure.closedValue(),
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        closure.startOutHandle()),
                unclosedBezier.get(1),
                AnimationKeyframe.scalar(
                        60, closure.closedValue(), AnimationCurveType.BEZIER, closure.endInHandle(), Optional.empty()));
        final AnimationScene closedLoopScene = proxy(AnimationScene.class, (m, a) -> switch (m.getName()) {
            case "loopMotion" -> true;
            case "durationFrames" -> 60;
            case "guid" -> "scene-loop-closed";
            case "name" -> "LoopIdleClosed";
            case "framesPerSecond" -> 30.0;
            case "startFrame" -> 0;
            case "tracks" ->
                List.of(fakeTrack(
                        "track-1",
                        "ModelTrack",
                        AnimationTrackKind.LIVE2D_MODEL,
                        List.of(fakeAttr(
                                "ParamAngleX", "Angle X", Optional.of(new ParameterId("ParamAngleX")), closedBezier))));
            case "markers", "userDataEvents" -> List.of();
            default -> throw new UnsupportedOperationException(m.getName());
        });
        final RuntimeExportPreflightReport closedReport = RuntimeExportPreflightEngine.evaluate(
                f.buildModel(),
                List.of(closedLoopScene),
                CoreRuntimeInfo.unavailable(),
                PhysicsSimulatorService.unavailable(),
                NativeExpressionPoseService.unavailable(),
                OwHitAreaService.unavailable(),
                "5.3.05",
                "snap-closed",
                RuntimeExportPreflightOptions.defaults().withStages(Set.of(RuntimeExportPreflightStage.MOTION3)),
                () -> false);
        assertTrue(closedReport.issues().stream().noneMatch(i -> i.code().startsWith("MOTION3_LOOP_")));
    }

    // -------------------------------------------------------------------------
    // Minimal proxy-based test fixture
    // -------------------------------------------------------------------------

    private static final class Fixture {
        final List<Parameter> parameters = new ArrayList<>();
        final List<Drawable> drawables = new ArrayList<>();
        final List<Deformer> deformers = new ArrayList<>();
        final List<Part> parts = new ArrayList<>();
        final List<Glue> glues = new ArrayList<>();
        final List<Alias> aliases = new ArrayList<>();
        final List<ArtPath> artPaths = new ArrayList<>();
        final List<AtlasTexture> atlases = new ArrayList<>();
        final List<ParameterGroup> parameterGroups = new ArrayList<>();
        EffectParameterGroups effectGroups = fakeEffectGroups(List.of("ParamAngleX"), List.of());
        PhysicsSettings physicsSettings = null;
        java.util.function.Function<CubismMocExportSettings, CubismMocExport> mocExportHandler = null;
        final AtomicInteger openReadScopeCalls = new AtomicInteger();
        final AtomicInteger closeReadScopeCalls = new AtomicInteger();

        static Fixture clean() {
            final Fixture f = new Fixture();
            f.parameters.add(fakeParameter("ParamAngleX", "Angle X", -30.0f, 30.0f, 0.0f));
            f.drawables.add(fakeDrawable("ArtMesh0", "Body Mesh", List.of(), List.of("ParamAngleX"), ""));
            f.parts.add(fakePart("PartBody", "Body", List.of()));
            f.atlases.add(fakeAtlas(0, "Atlas0", 2048, 2048, false));
            f.parameterGroups.add(fakeParamGroup("GroupHead", "Head", List.of("ParamAngleX")));
            return f;
        }

        AnimationScene cleanScene() {
            return fakeScene(
                    "scene-1",
                    "Idle",
                    30.0,
                    List.of(fakeTrack(
                            "track-1",
                            "ModelTrack",
                            AnimationTrackKind.LIVE2D_MODEL,
                            List.of(fakeAttr(
                                    "ParamAngleX",
                                    "Angle X",
                                    Optional.of(new ParameterId("ParamAngleX")),
                                    List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 10.0)))))));
        }

        CubismModel buildModel() {
            final Parameters paramsProxy = proxy(Parameters.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(parameters);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Drawables drawablesProxy = proxy(Drawables.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(drawables);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Deformers deformersProxy = proxy(Deformers.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(deformers);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Parts partsProxy = proxy(Parts.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(parts);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Glues gluesProxy = proxy(Glues.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(glues);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Aliases aliasesProxy = proxy(Aliases.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(aliases);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final ArtPaths artPathsProxy = proxy(ArtPaths.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(artPaths);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final ParameterGroups paramGroupsProxy = proxy(ParameterGroups.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.copyOf(parameterGroups);
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final ModelTextures texturesProxy = proxy(ModelTextures.class, (m, a) -> switch (m.getName()) {
                case "atlases", "textureAtlases" -> List.copyOf(atlases);
                case "modelImages" -> List.of();
                default -> throw new UnsupportedOperationException(m.getName());
            });

            return proxy(CubismModel.class, (m, a) -> switch (m.getName()) {
                case "id" -> new dev.turboism.sdk.cubism.id.ModelId("model-1");
                case "name" -> "TestModel";
                case "parameters" -> paramsProxy;
                case "drawables" -> drawablesProxy;
                case "deformers" -> deformersProxy;
                case "parts" -> partsProxy;
                case "glues" -> gluesProxy;
                case "aliases" -> aliasesProxy;
                case "artPaths" -> artPathsProxy;
                case "parameterGroups" -> paramGroupsProxy;
                case "textures" -> texturesProxy;
                case "effectParameterGroups" -> effectGroups;
                case "physicsSettings" -> physicsSettings;
                case "targetVersion" -> ModelTargetVersion.CUBISM_5_3;
                case "animationDocuments" -> List.of();
                case "openReadScope" -> {
                    openReadScopeCalls.incrementAndGet();
                    yield (CubismModel.ReadScope) closeReadScopeCalls::incrementAndGet;
                }
                case "exportMoc" -> {
                    if (mocExportHandler == null) {
                        throw new UnsupportedOperationException("exportMoc not configured");
                    }
                    yield mocExportHandler.apply((CubismMocExportSettings) a[0]);
                }
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }
    }

    private static EffectParameterGroups fakeEffectGroups(
            final List<String> eyeBlinkIds, final List<String> lipSyncIds) {
        return new EffectParameterGroups() {
            @Override
            public List<ParameterId> eyeBlinkParameterIds() {
                return eyeBlinkIds.stream().map(ParameterId::new).toList();
            }

            @Override
            public List<ParameterId> lipSyncParameterIds() {
                return lipSyncIds.stream().map(ParameterId::new).toList();
            }
        };
    }

    private static PhysicsSettings fakePhysicsSettings(
            final Integer settingFps, final List<PhysicsSettingsSource> sources) {
        return new PhysicsSettings() {
            @Override
            public float gravityX() {
                return 0.0f;
            }

            @Override
            public float gravityY() {
                return -1.0f;
            }

            @Override
            public float windX() {
                return 0.0f;
            }

            @Override
            public float windY() {
                return 0.0f;
            }

            @Override
            public Integer settingFps() {
                return settingFps;
            }

            @Override
            public List<PhysicsSettingsSource> sources() {
                return sources;
            }
        };
    }

    private static PhysicsSettingsSource fakePhysicsSource(
            final String id,
            final String name,
            final List<PhysicsSettings.InputBinding> inputs,
            final List<PhysicsSettings.OutputBinding> outputs,
            final List<PhysicsSettings.PendulumVertex> vertices) {
        return new PhysicsSettingsSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public float totalAngle() {
                return 0.0f;
            }

            @Override
            public int inputCount() {
                return inputs.size();
            }

            @Override
            public int outputCount() {
                return outputs.size();
            }

            @Override
            public int vertexCount() {
                return vertices.size();
            }

            @Override
            public List<PhysicsSettings.InputBinding> inputs() {
                return inputs;
            }

            @Override
            public List<PhysicsSettings.OutputBinding> outputs() {
                return outputs;
            }

            @Override
            public List<PhysicsSettings.PendulumVertex> vertices() {
                return vertices;
            }
        };
    }

    private static Parameter fakeParameter(
            final String id, final String name, final float min, final float max, final float def) {
        return proxy(Parameter.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ParameterId(id);
            case "name" -> name;
            case "minValue" -> min;
            case "maxValue" -> max;
            case "defaultValue" -> def;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static Drawable fakeDrawable(
            final String id,
            final String name,
            final List<String> clipMasks,
            final List<String> paramIds,
            final String userData) {
        return proxy(Drawable.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ArtMeshId(id);
            case "name" -> name;
            case "clippingMaskIds", "maskIds" ->
                clipMasks.stream().map(ArtMeshId::new).toList();
            case "boundParameterIds", "parameterIds" ->
                paramIds.stream().map(ParameterId::new).toList();
            case "userData" -> userData;
            case "parentDeformerId" -> Optional.<DeformerId>empty();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static Part fakePart(final String id, final String name, final List<String> maskDrawableIds) {
        return proxy(Part.class, (m, a) -> switch (m.getName()) {
            case "id" -> new PartId(id);
            case "name" -> name;
            case "maskDrawableIds", "maskIds" ->
                maskDrawableIds.stream().map(ArtMeshId::new).toList();
            case "parentId" -> Optional.<PartId>empty();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static Alias fakeAlias(final String id, final String name) {
        return proxy(Alias.class, (m, a) -> switch (m.getName()) {
            case "id" -> new dev.turboism.sdk.cubism.model.AliasId(id);
            case "name" -> name;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static AtlasTexture fakeAtlas(
            final int index, final String name, final int w, final int h, final boolean unused) {
        return proxy(AtlasTexture.class, (m, a) -> switch (m.getName()) {
            case "id" -> new dev.turboism.sdk.cubism.id.TextureAtlasId("Atlas_" + index);
            case "index" -> index;
            case "name" -> name;
            case "width" -> w;
            case "height" -> h;
            case "modelImageCount" -> unused ? 0 : 1;
            case "isUnused" -> unused;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static ParameterGroup fakeParamGroup(final String id, final String name, final List<String> memberIds) {
        return proxy(ParameterGroup.class, (m, a) -> switch (m.getName()) {
            case "id" -> new dev.turboism.sdk.cubism.id.ParameterGroupId(id);
            case "name" -> name;
            case "memberIds", "parameterIds" ->
                memberIds.stream().map(ParameterId::new).toList();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static AnimationScene fakeScene(
            final String guid, final String name, final double fps, final List<AnimationTrack> tracks) {
        return proxy(AnimationScene.class, (m, a) -> switch (m.getName()) {
            case "guid" -> guid;
            case "name" -> name;
            case "fps", "framesPerSecond" -> fps;
            case "durationFrames", "frameCount", "endFrame" -> 60;
            case "startFrame" -> 0;
            case "playheadFrame" -> 0;
            case "isLoop", "loop", "loopMotion" -> false;
            case "defaultCurveType" -> AnimationCurveType.LINEAR;
            case "tracks" -> tracks;
            case "markers", "userDataEvents" -> List.of();
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static AnimationTrack fakeTrack(
            final String guid, final String name, final AnimationTrackKind kind, final List<AnimationAttribute> attrs) {
        return proxy(AnimationTrack.class, (m, a) -> switch (m.getName()) {
            case "guid" -> guid;
            case "name" -> name;
            case "kind" -> kind;
            case "attributes" -> attrs;
            case "children" -> List.of();
            case "userDataEvents" -> Map.of();
            case "startFrame" -> 0;
            case "endFrame" -> 60;
            case "active", "editable", "visible" -> true;
            case "locked", "muted", "solo" -> false;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static AnimationAttribute fakeAttr(
            final String id,
            final String name,
            final Optional<ParameterId> paramId,
            final List<AnimationKeyframe> keyframes) {
        return proxy(AnimationAttribute.class, (m, a) -> switch (m.getName()) {
            case "id" -> id;
            case "name" -> name;
            case "guid" -> "attr-" + id;
            case "effectId" -> "Param";
            case "parameterId" -> paramId;
            case "partId" -> Optional.<PartId>empty();
            case "kind" -> AnimationAttributeKind.FLOAT;
            case "active" -> true;
            case "editable" -> true;
            case "keyframes" -> keyframes;
            case "fadeInTime" -> java.util.OptionalDouble.empty();
            case "fadeOutTime" -> java.util.OptionalDouble.empty();
            case "fadeInMillis", "fadeOutMillis" -> java.util.OptionalInt.empty();
            case "curveType", "defaultCurveType" -> AnimationCurveType.LINEAR;
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static CoreRuntimeInfo fakeCoreRuntime(final MocConsistency consistency) {
        final MocInspector inspector = new MocInspector() {
            @Override
            public MocVersion latestVersion() {
                return MocVersion.V5_3;
            }

            @Override
            public MocInfo inspect(final MocData moc) {
                return new MocInfo(MocVersion.V5_3, consistency);
            }
        };
        return new CoreRuntimeInfo() {
            @Override
            public CoreVersion version() {
                return new CoreVersion(5, 3, 5);
            }

            @Override
            public CoreCapabilities capabilities() {
                return new CoreCapabilities(true, true, true);
            }

            @Override
            public MocInspector mocInspector() {
                return inspector;
            }
        };
    }

    @FunctionalInterface
    private interface MethodHandler {
        Object invoke(java.lang.reflect.Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final MethodHandler handler) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "toString" -> iface.getSimpleName() + "@proxy";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> throw new UnsupportedOperationException(m.getName());
                };
            }
            final Object result = handler.invoke(m, a);
            if (m.getReturnType() == Optional.class && !(result instanceof Optional<?>)) {
                return Optional.ofNullable(result);
            }
            return result;
        });
    }
}
