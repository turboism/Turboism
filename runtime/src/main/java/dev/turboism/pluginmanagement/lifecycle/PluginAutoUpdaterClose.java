package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** Teardown helper ensuring plugin auto-updater executors always shut down on close. */
public final class PluginAutoUpdaterClose {
    private PluginAutoUpdaterClose() {}

    /**
     * Closes listener registrations, cancels detached downloads, and shuts down both updater executors
     * even if an earlier cleanup step throws.
     *
     * @param registrationsToClose listener registrations detached during close
     * @param cancelDownloads action cancelling detached in-flight downloads
     * @param executor primary updater executor
     * @param downloadExecutor parallel download executor
     */
    public static void closeResources(
            final List<Registration> registrationsToClose,
            final Runnable cancelDownloads,
            final ExecutorService executor,
            final ExecutorService downloadExecutor) {
        try {
            try {
                for (Registration registration : registrationsToClose) {
                    registration.close();
                }
            } finally {
                cancelDownloads.run();
            }
        } finally {
            try {
                executor.shutdownNow();
            } finally {
                downloadExecutor.shutdownNow();
            }
        }
    }
}
