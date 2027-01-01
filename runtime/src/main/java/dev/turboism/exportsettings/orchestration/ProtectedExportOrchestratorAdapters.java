package dev.turboism.exportsettings.orchestration;

import dev.turboism.exportsettings.watermark.HardeningParameterExpectation;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkPromptContract;
import dev.turboism.sdk.cubism.export.ProtectedExportCensus;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Package-private adapter factory methods connecting {@link ProtectedExportOrchestrator} to its
 * stage coordinators ({@link ProtectedExportBehaviorCoordinator},
 * {@link ProtectedExportRestoreCoordinator}, {@link ProtectedExportPreflightCoordinator}, and
 * {@link ProtectedExportDriverCoordinator}).
 */
final class ProtectedExportOrchestratorAdapters {

    private ProtectedExportOrchestratorAdapters() {}

    static ProtectedExportBehaviorCoordinator.BehaviorStagingBridge<
                    ProtectedExportStaging.BehaviorSnapshot, HardeningParameterExpectation>
            behaviorStagingBridge() {
        return new ProtectedExportBehaviorCoordinator.BehaviorStagingBridge<>() {
            @Override
            public String id(final HardeningParameterExpectation expectation) {
                return expectation.id();
            }

            @Override
            public float minimumValue(final HardeningParameterExpectation expectation) {
                return expectation.minimumValue();
            }

            @Override
            public float maximumValue(final HardeningParameterExpectation expectation) {
                return expectation.maximumValue();
            }

            @Override
            public float defaultValue(final HardeningParameterExpectation expectation) {
                return expectation.defaultValue();
            }

            @Override
            public List<Float> keys(final HardeningParameterExpectation expectation) {
                return expectation.keys();
            }

            @Override
            public ProtectedExportStaging.BehaviorSnapshot createSnapshot(
                    final List<ProtectedExportBehaviorCoordinator.SamplePoint> samples,
                    final Map<String, float[]> baseline,
                    final List<Map<String, float[]>> frames) {
                final List<ProtectedExportStaging.BehaviorSample> mapped = new ArrayList<>(samples.size());
                for (ProtectedExportBehaviorCoordinator.SamplePoint sample : samples) {
                    mapped.add(new ProtectedExportStaging.BehaviorSample(sample.parameterId(), sample.value()));
                }
                return new ProtectedExportStaging.BehaviorSnapshot(mapped, baseline, frames);
            }

            @Override
            public String behaviorDrift(
                    final ProtectedExportStaging.BehaviorSnapshot original,
                    final ProtectedExportStaging.BehaviorSnapshot mutated,
                    final Map<String, String> guidToToken) {
                return ProtectedExportStaging.behaviorDrift(original, mutated, guidToToken);
            }
        };
    }

    static ProtectedExportRestoreCoordinator.PathCleanup stagingPathCleanup() {
        return new ProtectedExportRestoreCoordinator.PathCleanup() {
            @Override
            public void deleteIfExists(final Path path) throws IOException {
                ProtectedExportStaging.deleteIfExists(path);
            }

            @Override
            public void deleteRecursively(final Path root) throws IOException {
                ProtectedExportStaging.deleteRecursively(root);
            }
        };
    }

    static ProtectedExportPreflightCoordinator.CensusOps<
                    ProtectedExportModelCensus.ModelCensus, HardeningParameterExpectation>
            preflightCensusOps(final ProtectedExportHostPort host, final ProtectedExportModelCensus modelCensus) {
        return new ProtectedExportPreflightCoordinator.CensusOps<>() {
            @Override
            public ProtectedExportModelCensus.ModelCensus censusModel(
                    final Object modelSource, final String failureKey) {
                return modelCensus.censusModel(modelSource, failureKey);
            }

            @Override
            public ProtectedExportCensus buildCensus(final Object modelSource) {
                try {
                    return ProtectedExportCensusBuilder.build(host, modelSource);
                } catch (ProtectedExportRejection rejection) {
                    throw new SessionRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY, rejection.getMessage());
                }
            }

            @Override
            public boolean sameDeformers(final ProtectedExportCensus source, final Object copySource) {
                try {
                    final ProtectedExportCensusBuilder.DeformerCensus copy =
                            ProtectedExportCensusBuilder.deformerCensus(host, copySource);
                    return source.deformerGuids().equals(copy.guids())
                            && source.deformerParentGuids().equals(copy.parentGuids());
                } catch (ProtectedExportRejection rejection) {
                    throw new SessionRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
                }
            }

            @Override
            public void verifyPlan(final ProtectedExportPlan plan, final ProtectedExportCensus census) {
                try {
                    ProtectedExportPlanAdmission.verify(plan, census);
                } catch (ProtectedExportRejection rejection) {
                    throw new SessionRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY, rejection.getMessage());
                }
            }

            @Override
            public Map<String, HardeningParameterExpectation> parameterExpectations(
                    final ProtectedExportModelCensus.ModelCensus census) {
                return modelCensus.parameterExpectations(census);
            }

            @Override
            public Set<String> partIdSet(final ProtectedExportModelCensus.ModelCensus census) {
                return modelCensus.partIdSet(census);
            }

            @Override
            public Set<String> glueIdSet(final ProtectedExportModelCensus.ModelCensus census) {
                return modelCensus.glueIdSet(census);
            }
        };
    }

    static ProtectedExportDriverCoordinator.WatermarkPrompter watermarkPromptBridge(
            final ProtectedExportOrchestrator.WatermarkPrompt prompt) {
        return request -> {
            final Optional<ProtectedExportWatermarkPromptContract.WatermarkInput> input =
                    prompt.prompt(new ProtectedExportWatermarkPromptContract.PromptRequest(
                            request.exportedAt(),
                            request.seed(),
                            request.modelName(),
                            request.initialAuthor(),
                            request.initialRecipient(),
                            request.initialNote(),
                            request.initialTemplate(),
                            request.watermarkSecret(),
                            request.locale(),
                            request.watermarkEnabled(),
                            request.visibleWatermarkEnabled(),
                            request.initialVisibleWatermarkText()));
            if (input == null || input.isEmpty()) {
                return Optional.empty();
            }
            final ProtectedExportWatermarkPromptContract.WatermarkInput value = input.orElseThrow();
            return Optional.of(new ProtectedExportDriverCoordinator.WatermarkPromptResult(
                    value.author(),
                    value.recipient(),
                    value.note(),
                    value.payloadTemplate(),
                    value.visibleWatermarkText()));
        };
    }
}
