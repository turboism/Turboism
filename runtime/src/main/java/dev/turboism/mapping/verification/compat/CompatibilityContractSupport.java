package dev.turboism.mapping.verification.compat;

import dev.turboism.compatibility.policy.ReviewedCubismReleases;
import dev.turboism.mapping.verification.contract.CapabilitySelectorDependencies;
import dev.turboism.mapping.verification.contract.CubismHostIdentity;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.selector.CubismSliceCatalog;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Package-private contract assembly and capability-condition evaluation helpers for compatibility resolution. */
final class CompatibilityContractSupport {

    private CompatibilityContractSupport() {}

    static SliceContract contract(
            final String sliceId,
            final CubismSliceCatalog.Candidate candidate,
            final StaticVerificationRecord record,
            final CubismHostIdentity identity,
            final boolean compatible,
            final HostArtifactDigest probedArtifact,
            final Set<String> verifiedAliases) {
        final boolean declaredGenerationBound = compatible
                && candidate.cubismVersion().equals(identity.version())
                && ReviewedCubismReleases.isReviewed(identity.version(), identity.build())
                && ReviewedHostArtifacts.admitsFullRuntime(identity.version());
        final Set<String> admitted = new LinkedHashSet<>();
        final Map<String, String> dropped = new LinkedHashMap<>();
        splitCapabilities(record, compatible, declaredGenerationBound, admitted, dropped);
        final Set<String> structural = CapabilitySelectorDependencies.capabilities(record, verifiedAliases);
        for (final String capability : record.capabilityIds()) {
            if (!structural.contains(capability)) {
                admitted.remove(capability);
                final String missing = CapabilitySelectorDependencies.requiredAliases(record, capability).stream()
                        .filter(alias -> !verifiedAliases.contains(alias))
                        .sorted()
                        .findFirst()
                        .orElse("unresolved");
                dropped.put(capability, "selector:" + missing);
            }
        }
        return new SliceContract(
                sliceId,
                candidate.cubismVersion(),
                candidate.recordFileName(),
                candidate.verificationId(),
                candidate.adapterSliceId(),
                identity.version(),
                identity.build(),
                probedArtifact,
                compatible,
                Set.copyOf(admitted),
                Map.copyOf(dropped));
    }

    /**
     * Per-capability admission under a compatibility binding. Every declared
     * {@code capabilityIds} entry carries the record's
     * {@code capabilityConditions}: {@code structure} survives on selector
     * evidence alone, {@code declaredGeneration} requires this slice to have
     * bound the host's declared reviewed generation (runtime hooks and
     * transaction bridges only install there), and {@code hook:<id>} resolves
     * the named hook's contract kind from the catalog — declared-generation
     * hooks follow the same rule, while artifact-digest hooks can never be
     * satisfied by an unreviewed archive. Unsatisfied conditions land in the
     * contract's {@code droppedCapabilities} so installers and diagnostics see
     * the reason, not just the absence.
     */
    private static void splitCapabilities(
            final StaticVerificationRecord record,
            final boolean compatible,
            final boolean declaredGenerationBound,
            final Set<String> admitted,
            final Map<String, String> dropped) {
        for (final String id : record.capabilityIds()) {
            final List<String> conditions =
                    record.capabilityConditions().getOrDefault(id, List.of("declaredGeneration"));
            final String failed = compatible ? unsatisfiedCondition(conditions, declaredGenerationBound) : null;
            if (failed == null) {
                admitted.add(id);
            } else {
                dropped.put(id, failed);
            }
        }
    }

    private static String unsatisfiedCondition(final List<String> conditions, final boolean declaredGenerationBound) {
        for (final String condition : conditions) {
            if ("structure".equals(condition)) {
                continue;
            }
            if ("declaredGeneration".equals(condition)) {
                if (!declaredGenerationBound) {
                    return condition;
                }
                continue;
            }
            if (condition.startsWith("hook:")) {
                final String hookId = condition.substring("hook:".length());
                final var kind = CubismSliceCatalog.hookContract(hookId);
                if (kind.isEmpty()) {
                    return condition;
                }
                final boolean satisfied =
                        switch (kind.orElseThrow()) {
                            case TRANSFORMED_TARGET -> true;
                            case DECLARED_GENERATION -> declaredGenerationBound;
                            case ARTIFACT_DIGEST -> false;
                        };
                if (!satisfied) {
                    return condition;
                }
                continue;
            }
            return condition;
        }
        return null;
    }
}
