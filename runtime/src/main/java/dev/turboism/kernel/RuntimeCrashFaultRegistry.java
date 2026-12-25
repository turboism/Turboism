package dev.turboism.kernel;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry of runtime plugin crash faults recorded after startup.
 *
 * <p>Populated directly by process-exit crash callbacks and dependent cascade unloads, and cleared
 * automatically when an affected plugin is subsequently loaded cleanly or explicitly unloaded.</p>
 */
final class RuntimeCrashFaultRegistry {

    /** Structured failure code for a plugin whose out-of-process worker exited unexpectedly. */
    static final String WORKER_CRASHED = "WORKER_CRASHED";

    /** Structured failure code for an active plugin cascade-unloaded after a required dependency crashed. */
    static final String DEPENDENCY_CRASHED = "DEPENDENCY_CRASHED";

    private final ConcurrentHashMap<String, CrashFault> faults = new ConcurrentHashMap<>();

    /**
     * Records a runtime crash fault for {@code pluginId} at the current instant.
     *
     * @param pluginId unique plugin identifier
     * @param code structured failure code (e.g. {@link #WORKER_CRASHED})
     * @param detail human-readable diagnostic summary (such as worker stderr summary)
     */
    void record(final String pluginId, final String code, final String detail) {
        record(pluginId, code, detail, Instant.now());
    }

    /**
     * Records a runtime crash fault for {@code pluginId} with an explicit timestamp.
     *
     * @param pluginId unique plugin identifier
     * @param code structured failure code
     * @param detail human-readable diagnostic summary
     * @param occurredAt crash detection timestamp
     */
    void record(final String pluginId, final String code, final String detail, final Instant occurredAt) {
        if (pluginId == null || pluginId.isBlank()) {
            return;
        }
        final String normalizedCode = (code == null || code.isBlank()) ? WORKER_CRASHED : code.strip();
        final String normalizedDetail = (detail == null || detail.isBlank()) ? normalizedCode : detail.strip();
        final Instant timestamp = occurredAt == null ? Instant.now() : occurredAt;
        faults.put(pluginId, new CrashFault(pluginId, normalizedCode, normalizedDetail, timestamp));
    }

    /**
     * Clears any recorded crash fault for {@code pluginId}.
     *
     * @param pluginId unique plugin identifier
     */
    void clear(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            return;
        }
        faults.remove(pluginId);
    }

    /**
     * Looks up the latest crash fault recorded for {@code pluginId}.
     *
     * @param pluginId unique plugin identifier
     * @return optional crash fault record
     */
    Optional<CrashFault> find(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(faults.get(pluginId));
    }

    /**
     * Returns an immutable point-in-time snapshot of all recorded crash faults.
     *
     * @return map of plugin id to crash fault
     */
    Map<String, CrashFault> snapshot() {
        return Map.copyOf(faults);
    }

    /**
     * Projects recorded crash faults as {@code pluginId -> diagnostic detail}.
     *
     * @return map of plugin id to diagnostic summary
     */
    Map<String, String> failureDetailsById() {
        if (faults.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> details = new LinkedHashMap<>();
        faults.forEach((id, fault) -> details.put(id, fault.detail()));
        return details;
    }

    /**
     * Projects recorded crash faults as {@code pluginId -> structured failure code}.
     *
     * @return map of plugin id to failure code
     */
    Map<String, String> failureCodesById() {
        if (faults.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> codes = new LinkedHashMap<>();
        faults.forEach((id, fault) -> codes.put(id, fault.code()));
        return codes;
    }

    /**
     * Immutable record of one runtime crash fault.
     *
     * @param pluginId unique plugin identifier
     * @param code structured failure code
     * @param detail diagnostic summary including stderr output when available
     * @param occurredAt crash detection timestamp
     */
    record CrashFault(String pluginId, String code, String detail, Instant occurredAt) {
        /**
         * Validates crash fault invariants.
         *
         * @param pluginId unique plugin identifier
         * @param code structured failure code
         * @param detail diagnostic summary
         * @param occurredAt crash detection timestamp
         */
        CrashFault {
            pluginId = Objects.requireNonNull(pluginId, "pluginId");
            code = Objects.requireNonNull(code, "code");
            detail = Objects.requireNonNull(detail, "detail");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }
}
