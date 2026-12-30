package dev.turboism.diagnostic;

import dev.turboism.adapter.cubism.optimization.interpolation.VerifiedMeshInterpolationInstaller;
import java.lang.instrument.Instrumentation;

/** Isolated carrier for the actual reflection-only production candidate. */
public final class CatRuntimeInterpolationAgent {
    public static VerifiedMeshInterpolationInstaller.Installation installation;

    public static void premain(String args, Instrumentation instrumentation) {
        installation = VerifiedMeshInterpolationInstaller.install(instrumentation, System.err::println);
        if (installation == null) throw new IllegalStateException("production candidate installation refused");
    }
}
