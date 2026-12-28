package dev.turboism.pluginmanagement.install;

import dev.turboism.runtime.exec.RuntimeThreads;
import java.util.concurrent.ThreadFactory;

/** Thread factory for the serial plugin installation worker lane. */
public final class InstallThreadFactory implements ThreadFactory {
    @Override
    public Thread newThread(final Runnable work) {
        return RuntimeThreads.daemonThreadsWithFixedName("turboism-plugin-install")
                .newThread(work);
    }
}
