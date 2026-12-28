package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.io.Sha256;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.ProtectedExportHardeningPolicy;
import dev.turboism.exportsettings.ProtectedExportHostOperations;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import dev.turboism.exportsettings.ProtectedExportStaging;
import dev.turboism.sdk.cubism.export.ProtectedExportCensus;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Coordinates the preflight, plan-admission, and disposable-copy binding phases
 * of a protected-export session.
 *
 * @param <C> model census snapshot type
 * @param <T> staged texture page type
 * @param <H> hardening validation type
 */
public final class ProtectedExportPreflightCoordinator<C, T, H> {

    /**
     * Seams into package-private census, deformer-census, and plan-admission helpers
     * in {@code dev.turboism.exportsettings}.
     */
    public interface CensusOps<C> {
        C censusModel(Object modelSource, String failureKey);

        ProtectedExportCensus buildCensus(Object modelSource);

        boolean sameDeformers(ProtectedExportCensus source, Object copySource);

        void verifyPlan(ProtectedExportPlan plan, ProtectedExportCensus census);

        Map<String, ProtectedExportStaging.ParameterExpectation> parameterExpectations(C census);

        Set<String> partIdSet(C census);

        Set<String> glueIdSet(C census);
    }

    private final ProtectedExportHostOperations host;
    private final Path stagingRoot;
    private final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier;
    private final ProtectedExportSessionGuards guards;
    private final ProtectedExportRestoreCoordinator restoreCoordinator;
    private final CensusOps<C> censusOps;

    public ProtectedExportPreflightCoordinator(
            final ProtectedExportHostOperations host,
            final Path stagingRoot,
            final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier,
            final ProtectedExportSessionGuards guards,
            final ProtectedExportRestoreCoordinator restoreCoordinator,
            final CensusOps<C> censusOps) {
        this.host = Objects.requireNonNull(host, "host");
        this.stagingRoot = Objects.requireNonNull(stagingRoot, "stagingRoot");
        this.hardeningPolicySupplier = Objects.requireNonNull(hardeningPolicySupplier, "hardeningPolicySupplier");
        this.guards = Objects.requireNonNull(guards, "guards");
        this.restoreCoordinator = Objects.requireNonNull(restoreCoordinator, "restoreCoordinator");
        this.censusOps = Objects.requireNonNull(censusOps, "censusOps");
    }

    public void preflight(final ProtectedExportSession<C, T, H> session) throws Exception {
        final long generation = session.hostGeneration;
        final ProtectedExportHardeningPolicy policy =
                Objects.requireNonNullElse(hardeningPolicySupplier.get(), ProtectedExportHardeningPolicy.BASELINE);
        session.hardeningPolicy = policy;
        session.exportedAt = Instant.now();
        guards.onEdt(() -> {
            guards.requireGeneration(session, generation);
            guards.requireLiveDocument(session);
            restoreCoordinator.snapshotInvariants(session);
            final boolean usesExtended = host.usesExtendedInterpolation(session.modelSource);
            session.usesExtendedInterpolation = usesExtended;
            if (usesExtended && policy.deformerMode() == ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN) {
                throw new OrchestrationRejection(
                        ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY, "extended-interpolation");
            }
            session.modelGuid = host.modelSourceGuid(session.modelSource);
            session.originalCensus =
                    censusOps.censusModel(session.modelSource, ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY);
            session.census = censusOps.buildCensus(session.modelSource);
            return null;
        });
        session.plan = admitPlan(session);
        try {
            final Path sourcePath = session.sourceFile.toPath();
            session.sourceMetadata = SourceFileMetadata.read(sourcePath);
            if (session.modelGuid == null || session.modelGuid.isBlank()) {
                session.sourceSha256 = Sha256.hex(sourcePath);
            }
        } catch (IOException failure) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY);
        }
        session.phase = ProtectedExportOrchestrator.Phase.PREFLIGHTED;
    }

    public void bindCopy(final ProtectedExportSession<C, T, H> session) throws Exception {
        final Path stagingDir;
        try {
            Files.createDirectories(stagingRoot);
            stagingDir = Files.createTempDirectory(stagingRoot, "protected-export-" + session.id + "-");
            session.stagingDir = stagingDir;
            session.copyFile = stagingDir.resolve(session.sourceFile.getName()).toFile();
        } catch (IOException failure) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
        }
        guards.onEdt(() -> {
            guards.requireGeneration(session, session.hostGeneration);
            if (!host.serializeModelSource(session.modelSource, session.copyFile) || !session.copyFile.isFile()) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
            }
            host.openFile(session.copyFile);
            return null;
        });
        final Object bound = restoreCoordinator.awaitBound(session, session.copyFile, false);
        if (bound == null || bound == session.document) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
        }
        final Object copySource = guards.onEdt(() -> {
            if (!host.projectContains(session.document)) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
            }
            final Object source = host.documentModelSource(bound);
            if (source == null || source == session.modelSource) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
            }
            final Object instance = host.modelSourceCurrentInstance(source);
            if (instance == null) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
            }
            session.copyModelInstance = instance;
            return source;
        });
        session.copyDocument = bound;
        session.copyModelSource = copySource;
        final boolean deformersMatch =
                Boolean.TRUE.equals(guards.onEdt(() -> censusOps.sameDeformers(session.census, copySource)));
        if (!deformersMatch) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
        }
        session.censusBefore = guards.onEdt(() -> {
            final C census = censusOps.censusModel(copySource, ProtectedExportOrchestrator.BIND_FAILED_KEY);
            if (!census.equals(session.originalCensus)) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.BIND_FAILED_KEY);
            }
            return census;
        });
        session.expectedParameters = censusOps.parameterExpectations(session.censusBefore);
        session.expectedPartIds = censusOps.partIdSet(session.censusBefore);
        session.expectedGlueIds = censusOps.glueIdSet(session.censusBefore);
        session.phase = ProtectedExportOrchestrator.Phase.COPY_BOUND;
    }

    /** The verified plan of an armed session; without one nothing may be rewritten. */
    public static ProtectedExportPlan requirePlan(final ProtectedExportSession<?, ?, ?> session) {
        final ProtectedExportPlan plan = session.plan;
        if (plan == null) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY);
        }
        return plan;
    }

    private ProtectedExportPlan admitPlan(final ProtectedExportSession<?, ?, ?> session) {
        final ProtectedExportPlanResult result;
        try {
            result = session.planner.plan(session.census);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new OrchestrationRejection(
                    ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY,
                    "planner-failed:" + SourceFileMetadata.describe(failure));
        }
        if (result == null) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY, "planner-unavailable");
        }
        if (result instanceof ProtectedExportPlanResult.Rejected rejected) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY, rejected.reasonKey());
        }
        if (!(result instanceof ProtectedExportPlanResult.Admitted admitted)) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY, "planner-unavailable");
        }
        censusOps.verifyPlan(admitted.plan(), session.census);
        return admitted.plan();
    }
}
