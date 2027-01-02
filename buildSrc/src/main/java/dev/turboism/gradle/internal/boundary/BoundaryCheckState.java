package dev.turboism.gradle.internal.boundary;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.gradle.api.logging.Logger;

/** Mutable execution state shared across boundary check passes within a single task run. */
final class BoundaryCheckState {

    private final Logger logger;
    private boolean failed;
    private final SubPackageRuleEvaluator.WaiverTracker waivers = new SubPackageRuleEvaluator.WaiverTracker();
    private final Map<String, Set<String>> scannedFilesByFamily = new HashMap<>();

    BoundaryCheckState(Logger logger) {
        this.logger = logger;
    }

    void reject(String message) {
        logger.error(message);
        failed = true;
    }

    boolean claimFile(String ruleFamily, File file) {
        try {
            return scannedFilesByFamily
                    .computeIfAbsent(ruleFamily, k -> new HashSet<>())
                    .add(file.getCanonicalPath());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    boolean hasFailed() {
        return failed;
    }

    SubPackageRuleEvaluator.WaiverTracker waivers() {
        return waivers;
    }
}
