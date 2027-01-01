package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.io.Sha256;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.watermark.OrchestrationHardeningPolicy;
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
 * @param <BS> behavior snapshot type
 * @param <PE> parameter expectation type
 * @param <PS> physics setting expectation type
 */
public final class ProtectedExportPreflightCoordinator<C, T, H, BS, PE, PS> {

    /**
     * Seams into package-private census, deformer-census, and plan-admission helpers
     * in {@code dev.turboism.exportsettings}.
     *
     * @param <C> internal model census type
     * @param <PE> parameter expectation type
     */
    public interface CensusOps<C, PE> {
        /**
         * Captures an internal model census on the EDT.
         *
         * @param modelSource host model source handle
         * @param failureKey bounded failure key to report if census capture fails
         * @return captured model census
         */
        C censusModel(Object modelSource, String failureKey);

        /**
         * Builds the public SDK export census for {@code modelSource}.
         *
         * @param modelSource host model source handle
         * @return built export census
         */
        ProtectedExportCensus buildCensus(Object modelSource);

        /**
         * Checks whether the copy model source has the same deformer hierarchy as {@code source}.
         *
         * @param source original model census
         * @param copySource disposable copy model source handle
         * @return {@code true} if deformer structures match
         */
        boolean sameDeformers(ProtectedExportCensus source, Object copySource);

        /**
         * Verifies that {@code plan} is admitted against {@code census}.
         *
         * @param plan admitted export plan
         * @param census source model census
         */
        void verifyPlan(ProtectedExportPlan plan, ProtectedExportCensus census);

        /**
         * Extracts parameter expectations from {@code census}.
         *
         * @param census model census snapshot
         * @return parameter expectations keyed by parameter ID
         */
        Map<String, PE> parameterExpectations(C census);

        /**
         * Extracts the authored Part ID set from {@code census}.
         *
         * @param census model census snapshot
         * @return set of Part IDs
         */
        Set<String> partIdSet(C census);

        /**
         * Extracts the authored Glue ID set from {@code census}.
         *
         * @param census model census snapshot
         * @return set of Glue IDs
         */
        Set<String> glueIdSet(C census);
    }

    private final ProtectedExportHostPort host;
    private final Path stagingRoot;
    private final Supplier<? extends OrchestrationHardeningPolicy> hardeningPolicySupplier;
    private final OrchestrationHardeningPolicy baselinePolicy;
    private final ProtectedExportSessionGuards guards;
    private final ProtectedExportRestoreCoordinator restoreCoordinator;
    private final CensusOps<C, PE> censusOps;

    /**
     * Creates a preflight and copy-binding coordinator.
     *
     * @param host host model operations port
     * @param stagingRoot root directory for temporary session staging
     * @param hardeningPolicySupplier supplier providing the active hardening policy
     * @param baselinePolicy fallback baseline hardening policy
     * @param guards shared session guards
     * @param restoreCoordinator restore and lifecycle wait coordinator
     * @param censusOps census and plan verification callbacks
     */
    public ProtectedExportPreflightCoordinator(
            final ProtectedExportHostPort host,
            final Path stagingRoot,
            final Supplier<? extends OrchestrationHardeningPolicy> hardeningPolicySupplier,
            final OrchestrationHardeningPolicy baselinePolicy,
            final ProtectedExportSessionGuards guards,
            final ProtectedExportRestoreCoordinator restoreCoordinator,
            final CensusOps<C, PE> censusOps) {
        this.host = Objects.requireNonNull(host, "host");
        this.stagingRoot = Objects.requireNonNull(stagingRoot, "stagingRoot");
        this.hardeningPolicySupplier = Objects.requireNonNull(hardeningPolicySupplier, "hardeningPolicySupplier");
        this.baselinePolicy = Objects.requireNonNull(baselinePolicy, "baselinePolicy");
        this.guards = Objects.requireNonNull(guards, "guards");
        this.restoreCoordinator = Objects.requireNonNull(restoreCoordinator, "restoreCoordinator");
        this.censusOps = Objects.requireNonNull(censusOps, "censusOps");
    }

    /**
     * Captures preflight invariants, builds the model census, admits the export plan,
     * and records source file metadata.
     *
     * @param session active export session
     * @throws Exception if EDT marshalling or preflight validation fails
     */
    public void preflight(final ProtectedExportSession<C, T, H, BS, PE, PS> session) throws Exception {
        final long generation = session.hostGeneration;
        final OrchestrationHardeningPolicy policy =
                Objects.requireNonNullElse(hardeningPolicySupplier.get(), baselinePolicy);
        session.hardeningPolicy = policy;
        session.exportedAt = Instant.now();
        guards.onEdt(() -> {
            guards.requireGeneration(session, generation);
            guards.requireLiveDocument(session);
            restoreCoordinator.snapshotInvariants(session);
            final boolean usesExtended = host.usesExtendedInterpolation(session.modelSource);
            session.usesExtendedInterpolation = usesExtended;
            if (usesExtended && policy.isStrictFlatten()) {
                throw new OrchestrationRejection(
                        ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY, "extended-interpolation");
            }
            session.modelGuid = host.modelSourceGuid(session.modelSource);
            session.originalCensus =
                    censusOps.censusModel(session.modelSource, ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY);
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
            throw new OrchestrationRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY);
        }
        session.phase = OrchestrationPhase.PREFLIGHTED;
    }

    /**
     * Serializes a disposable copy into session staging, opens it in the host, and verifies
     * that its census matches the authoring model.
     *
     * @param session active export session
     * @throws Exception if EDT marshalling or copy binding fails
     */
    public void bindCopy(final ProtectedExportSession<C, T, H, BS, PE, PS> session) throws Exception {
        final Path stagingDir;
        try {
            Files.createDirectories(stagingRoot);
            stagingDir = Files.createTempDirectory(stagingRoot, "protected-export-" + session.id + "-");
            session.stagingDir = stagingDir;
            session.copyFile = stagingDir.resolve(session.sourceFile.getName()).toFile();
        } catch (IOException failure) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
        }
        guards.onEdt(() -> {
            guards.requireGeneration(session, session.hostGeneration);
            if (!host.serializeModelSource(session.modelSource, session.copyFile) || !session.copyFile.isFile()) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
            }
            host.openFile(session.copyFile);
            return null;
        });
        final Object bound = restoreCoordinator.awaitBound(session, session.copyFile, false);
        if (bound == null || bound == session.document) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
        }
        final Object copySource = guards.onEdt(() -> {
            if (!host.projectContains(session.document)) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
            }
            final Object source = host.documentModelSource(bound);
            if (source == null || source == session.modelSource) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
            }
            final Object instance = host.modelSourceCurrentInstance(source);
            if (instance == null) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
            }
            session.copyModelInstance = instance;
            return source;
        });
        session.copyDocument = bound;
        session.copyModelSource = copySource;
        final boolean deformersMatch =
                Boolean.TRUE.equals(guards.onEdt(() -> censusOps.sameDeformers(session.census, copySource)));
        if (!deformersMatch) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
        }
        session.censusBefore = guards.onEdt(() -> {
            final C census = censusOps.censusModel(copySource, ProtectedExportFailureKeys.BIND_FAILED_KEY);
            if (!census.equals(session.originalCensus)) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.BIND_FAILED_KEY);
            }
            return census;
        });
        session.expectedParameters = censusOps.parameterExpectations(session.censusBefore);
        session.expectedPartIds = censusOps.partIdSet(session.censusBefore);
        session.expectedGlueIds = censusOps.glueIdSet(session.censusBefore);
        session.phase = OrchestrationPhase.COPY_BOUND;
    }

    /**
     * Returns the verified plan of an armed session; without one nothing may be rewritten.
     *
     * @param session active export session
     * @return verified protected-export plan
     */
    public static ProtectedExportPlan requirePlan(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        final ProtectedExportPlan plan = session.plan;
        if (plan == null) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY);
        }
        return plan;
    }

    private ProtectedExportPlan admitPlan(final ProtectedExportSession<C, T, H, BS, PE, PS> session) {
        final ProtectedExportPlanResult result;
        try {
            result = session.planner.plan(session.census);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new OrchestrationRejection(
                    ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY,
                    "planner-failed:" + SourceFileMetadata.describe(failure));
        }
        if (result == null) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY, "planner-unavailable");
        }
        if (result instanceof ProtectedExportPlanResult.Rejected rejected) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY, rejected.reasonKey());
        }
        if (!(result instanceof ProtectedExportPlanResult.Admitted admitted)) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY, "planner-unavailable");
        }
        censusOps.verifyPlan(admitted.plan(), session.census);
        return admitted.plan();
    }
}
