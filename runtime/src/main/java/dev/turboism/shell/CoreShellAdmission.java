package dev.turboism.shell;

import dev.turboism.internal.core.ShellAdmission;
import dev.turboism.internal.core.ShellHandle;
import dev.turboism.internal.core.ShellServices;

/**
 * {@link ShellAdmission} SPI provider supplying the built-in {@link CoreShell} without requiring
 * {@code dev.turboism.kernel} to reference {@code dev.turboism.shell} directly.
 */
public final class CoreShellAdmission implements ShellAdmission {

    @Override
    public ShellHandle create(final ShellServices services) {
        return new CoreShell(services);
    }
}
