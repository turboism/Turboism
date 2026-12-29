package dev.turboism.script.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;

/**
 * Package-private collaborator managing standalone Python plugin {@link Registration} handles and
 * reverse-order teardown for {@link PythonHostManager.PluginSession}.
 */
final class StandalonePluginEventRegistrations {

    private final List<Registration> registrations = new ArrayList<>();
    private volatile boolean standaloneManaged;
    private volatile PluginContext standalonePluginContext;

    void markStandaloneManaged(final PluginContext pluginContext) {
        this.standalonePluginContext = pluginContext;
        this.standaloneManaged = true;
    }

    boolean isStandaloneManaged() {
        return standaloneManaged && standalonePluginContext != null;
    }

    PluginContext standalonePluginContext() {
        return standalonePluginContext;
    }

    boolean hasRegistrations() {
        synchronized (registrations) {
            return !registrations.isEmpty();
        }
    }

    void setRegistrations(final List<Registration> next) {
        synchronized (registrations) {
            registrations.clear();
            registrations.addAll(next);
        }
    }

    void closeAll() {
        final List<Registration> toClose;
        synchronized (registrations) {
            if (registrations.isEmpty()) {
                return;
            }
            toClose = new ArrayList<>(registrations);
            registrations.clear();
        }
        for (int i = toClose.size() - 1; i >= 0; i--) {
            try {
                toClose.get(i).close();
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
    }
}
