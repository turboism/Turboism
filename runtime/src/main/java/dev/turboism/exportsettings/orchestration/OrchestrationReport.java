package dev.turboism.exportsettings.orchestration;

import java.nio.file.Path;
import java.util.List;

/**
 * Terminal outcome snapshot produced by {@link ProtectedExportSession} and adapted to
 * {@code ProtectedExportOrchestrator.Report} by the parent package.
 *
 * @param sessionId monotonic session identifier
 * @param reached furthest phase reached before completion or rejection
 * @param published whether validated output was published to the real destination
 * @param failureKey bounded failure key, or {@code null} when published
 * @param publishedFiles files published to the real destination
 * @param failureDetail optional bounded diagnostic detail
 * @param originalRestored whether post-session verification confirmed original document restoration
 * @param cleanupErrors any cleanup failures observed during teardown
 */
public record OrchestrationReport(
        long sessionId,
        OrchestrationPhase reached,
        boolean published,
        String failureKey,
        List<Path> publishedFiles,
        String failureDetail,
        boolean originalRestored,
        List<String> cleanupErrors) {}
