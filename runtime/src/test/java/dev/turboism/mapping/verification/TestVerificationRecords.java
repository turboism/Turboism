package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Test-only reader for materialized verification records.
 *
 * <p>Routing tests must compare production decisions against the reviewed record instead of a
 * hand-written expectation, so they read the same generated record the runtime loads.</p>
 */
public final class TestVerificationRecords {

    private static final String GENERATED_RECORDS = "build/generated/verification";

    private TestVerificationRecords() {}

    /**
     * Returns the selector a reviewed release's record pins under {@code alias}.
     *
     * @param version reviewed Cubism version
     * @param family verification family, such as {@code ui-control-appearance}
     * @param alias selector alias
     * @return the recorded selector
     * @throws IllegalStateException when the release has no record or no such selector
     * @throws IOException when the record cannot be read
     */
    public static StaticSelector selector(final String version, final String family, final String alias)
            throws IOException {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(alias, "alias");
        final Path record = EditorSelectorContractTestPaths.projectRoot()
                .resolve(GENERATED_RECORDS)
                .resolve("cubism-" + version + "-" + family + ".json");
        final StaticVerificationRecord loaded =
                new StaticVerificationRecordLoader().load(record).record();
        return loaded.selectors().stream()
                .filter(selector -> alias.equals(selector.alias()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(version + " records no selector for " + alias));
    }
}
