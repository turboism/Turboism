package dev.turboism.plugin.mcp.support;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;

/**
 * Releases the registrations that a partially completed subscription sequence already created.
 *
 * <p>Sequential {@code EventBus#subscribe} calls hand back one {@link Registration} per call, so a
 * sequence that fails midway leaves every earlier subscription live. Unwinding in reverse creation
 * order releases them the way the sequence was built, and a cleanup failure never replaces the
 * failure that interrupted the sequence.</p>
 */
public final class McpRegistrationCleanup {

    /**
     * Closes {@code created} in reverse creation order after {@code failure} interrupted the
     * sequence that produced it.
     *
     * <p>Every cleanup failure is suppressed onto {@code failure} so the original cause keeps
     * propagating. A fatal cleanup failure ({@link VirtualMachineError} or {@link ThreadDeath})
     * outranks a containable {@code failure}: it is thrown with {@code failure} suppressed onto it,
     * which replaces the caller's own rethrow of {@code failure}.</p>
     *
     * @param created the registrations created before the failure, in creation order
     * @param failure the failure that interrupted the creation sequence
     * @throws Error when a cleanup failure is fatal and {@code failure} is not
     */
    public static void closeAfterFailure(final List<? extends Registration> created, final Throwable failure) {
        Throwable primary = failure;
        for (int index = created.size() - 1; index >= 0; index--) {
            try {
                created.get(index).close();
            } catch (RuntimeException | Error cleanup) {
                // @containment-exempt: every remaining registration still closes below, and a fatal
                // cleanup failure is thrown as the primary failure instead of being swallowed.
                if (cleanup == primary) {
                    continue;
                }
                if (isFatal(cleanup) && !isFatal(primary)) {
                    cleanup.addSuppressed(primary);
                    primary = cleanup;
                } else {
                    primary.addSuppressed(cleanup);
                }
            }
        }
        if (primary instanceof Error fatal && primary != failure) {
            throw fatal;
        }
    }

    /**
     * Closes {@code registrations} in reverse creation order, ignoring containable cleanup failures.
     *
     * <p>This is the shutdown shape: a listener that refuses to unsubscribe must not stop the
     * remaining ones from being released, while a fatal JVM condition still escapes.</p>
     *
     * @param registrations the registrations to close
     */
    public static void closeBestEffort(final List<? extends Registration> registrations) {
        for (int index = registrations.size() - 1; index >= 0; index--) {
            try {
                registrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort unsubscribe during transport shutdown.
            }
        }
    }

    private static boolean isFatal(final Throwable failure) {
        return failure instanceof VirtualMachineError || failure instanceof ThreadDeath;
    }

    private McpRegistrationCleanup() {}
}
