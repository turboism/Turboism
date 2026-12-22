package dev.turboism.kernel;

import dev.turboism.script.host.PythonHostManager;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Adapts an out-of-process full-lifecycle Python plugin to the standard {@link TurboismPlugin}
 * lifecycle so it participates identically in admission, enable/disable, hot-reload, and teardown.
 */
final class PythonPluginBridge implements TurboismPlugin {

    private final PythonHostManager host;
    private final PluginDescriptor descriptor;
    private final PythonPluginSpec spec;
    private final DisposableScope pluginScope;
    private volatile PythonHostManager.PluginSession session;

    PythonPluginBridge(
            final PythonHostManager host,
            final PluginDescriptor descriptor,
            final PythonPluginSpec spec,
            final DisposableScope pluginScope) {
        this.host = Objects.requireNonNull(host, "host");
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.spec = Objects.requireNonNull(spec, "spec");
        this.pluginScope = Objects.requireNonNull(pluginScope, "pluginScope");
    }

    @Override
    public void init(final PluginContext context) throws Exception {
        final Set<String> permissions = descriptor.permissions().stream()
                .map(PluginDescriptor.PermissionRef::id)
                .collect(Collectors.toUnmodifiableSet());
        this.session = host.initPlugin(
                descriptor.id(),
                spec.entryFile(),
                spec.entrySymbol(),
                permissions,
                context,
                pluginScope,
                spec.vendorDir().orElse(null));
    }

    @Override
    public void enable() throws Exception {
        final PythonHostManager.PluginSession active = this.session;
        if (active == null) {
            throw new IllegalStateException("Python plugin was not initialized: " + descriptor.id());
        }
        host.enablePlugin(active);
    }

    @Override
    public void disable() throws Exception {
        final PythonHostManager.PluginSession active = this.session;
        if (active != null) {
            host.disablePlugin(active);
        }
    }

    @Override
    public void shutdown() throws Exception {
        final PythonHostManager.PluginSession active = this.session;
        this.session = null;
        if (active != null) {
            host.shutdownPlugin(active);
        }
    }
}
