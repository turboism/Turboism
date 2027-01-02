package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.contract.StaticVerificationReport;
import dev.turboism.mapping.verification.contract.StaticVerificationStatus;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import dev.turboism.mapping.verification.resolver.VerifiedAccessPlan;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Test-only package bridge that loads a reviewed slice JSON record, runs full
 * {@link StaticSelectorVerifier} SHA-256 and bytecode verification against the real
 * {@code Live2D_Cubism.jar}, and returns a {@link VerifiedMemberResolver} without invoking
 * {@code HostClassSourceAttestor} (which requires host {@code app/lib} dependencies).
 */
public final class StaticSliceResolver21JarBridge {

    private static final StaticVerificationRecordLoader LOADER = new StaticVerificationRecordLoader();
    private static final StaticSelectorVerifier VERIFIER = new StaticSelectorVerifier();

    private StaticSliceResolver21JarBridge() {}

    /**
     * Verifies {@code recordBytes} against {@code jarPath} and builds a
     * {@link VerifiedMemberResolver} bound to {@code hostClassLoader}.
     *
     * @param recordBytes raw UTF-8 JSON bytes of the reviewed slice verification record
     * @param sourceName logical source name for diagnostics
     * @param jarPath path to the reviewed {@code Live2D_Cubism.jar}
     * @param hostClassLoader isolated class loader for the reviewed release
     * @return statically verified member resolver
     * @throws IOException if the record or JAR cannot be read
     */
    public static VerifiedMemberResolver verifyAndCreate(
            final byte[] recordBytes, final String sourceName, final Path jarPath, final ClassLoader hostClassLoader)
            throws IOException {
        final StaticVerificationRecord record =
                LOADER.load(recordBytes, sourceName).record();
        final StaticVerificationReport report = VERIFIER.verify(jarPath, record.artifact(), record.selectors());
        if (!report.artifactMatched()
                || report.results().stream()
                        .anyMatch(result -> result.status() != StaticVerificationStatus.VERIFIED_STATIC)) {
            throw new IllegalStateException(
                    "Static slice verification failed for " + sourceName + " against " + jarPath);
        }
        return new VerifiedMemberResolver(VerifiedAccessPlan.from(record, report), hostClassLoader);
    }
}
