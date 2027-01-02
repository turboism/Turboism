package dev.turboism.bootstrap.installer.export;

import dev.turboism.adapter.cubism.bytecode.export.ProtectedExportChooserRedirectTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Thin, reversible installer for the protected-export chooser-redirect transformer.
 *
 * <p>Owns only the bytecode seam on {@code com/live2d/cubism/doc/model/exporter/b}; the
 * bridge callback it reaches is published by {@link VerifiedExportSettingsHookInstaller},
 * which must already be installed. With no armed orchestration session the redirect
 * callback passes every pick through unchanged, so native export stays byte-identical.</p>
 */
public final class VerifiedProtectedExportHookInstaller implements AutoCloseable {
    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedProtectedExportHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param exporterOwner the exporterOwner
     * @param exportEntry the exportEntry
     * @param moc3Continuation the moc3Continuation
     * @param moc3Chooser the moc3Chooser
     * @param gatedContinuation the gatedContinuation
     * @param gatedChooser the gatedChooser
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedProtectedExportHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector exporterOwner,
            final StaticSelector exportEntry,
            final StaticSelector moc3Continuation,
            final StaticSelector moc3Chooser,
            final StaticSelector gatedContinuation,
            final StaticSelector gatedChooser,
            final ClassLoader hostClassLoader) {
        this(
                instrumentation,
                exporterOwner,
                exportEntry,
                moc3Continuation,
                moc3Chooser,
                gatedContinuation,
                gatedChooser,
                hostClassLoader,
                null);
    }

    private VerifiedProtectedExportHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector exporterOwner,
            final StaticSelector exportEntry,
            final StaticSelector moc3Continuation,
            final StaticSelector moc3Chooser,
            final StaticSelector gatedContinuation,
            final StaticSelector gatedChooser,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final String targetClassName = requireExactExporterShape(
                exporterOwner, exportEntry, moc3Continuation, moc3Chooser, gatedContinuation, gatedChooser);
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final ProtectedExportChooserRedirectTransformer transformer = new ProtectedExportChooserRedirectTransformer(
                exporterOwner.ownerInternalName(),
                exportEntry.memberName(),
                exportEntry.descriptor(),
                moc3Continuation.memberName(),
                moc3Continuation.descriptor(),
                moc3Chooser.memberName(),
                moc3Chooser.descriptor(),
                gatedContinuation.memberName(),
                gatedContinuation.descriptor(),
                gatedChooser.memberName(),
                gatedChooser.descriptor(),
                hostClassLoader);
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.protected-export",
                "protected export",
                Set.of(targetClassName),
                () -> List.of(transformer),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.BEST_EFFORT_AFTER_BRIDGE_UNINSTALL)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Class retransformation is unavailable.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /**
     * Builds the installer from a reviewed host profile.
     *
     * <p>The reviewed profile table is the admission authority: a version without a
     * chooser-redirect profile never reaches this factory, and a profile whose
     * declared version is absent from the table is refused here.</p>
     *
     * @return an uninstalled installer; callers must call {@link #install()}
     * @throws IllegalArgumentException if the profile is not a reviewed chooser profile
     * @param instrumentation the instrumentation
     * @param profile the profile
     * @param hostClassLoader the hostClassLoader
     */
    public static VerifiedProtectedExportHookInstaller fromHostProfile(
            final Instrumentation instrumentation,
            final ProtectedExportChooserProfile profile,
            final ClassLoader hostClassLoader) {
        return fromHostProfile(instrumentation, profile, hostClassLoader, null);
    }

    /**
     * Builds the installer from a reviewed host profile using the phase's loaded-class snapshot.
     *
     * @param instrumentation the instrumentation
     * @param profile the profile
     * @param hostClassLoader the hostClassLoader
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null}
     * @return an uninstalled installer; callers must call {@link #install()}
     * @throws IllegalArgumentException if the profile is not a reviewed chooser profile
     */
    public static VerifiedProtectedExportHookInstaller fromHostProfile(
            final Instrumentation instrumentation,
            final ProtectedExportChooserProfile profile,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        final ProtectedExportChooserProfile requested = Objects.requireNonNull(profile, "profile");
        if (!ProtectedExportChooserProfile.supportsHostVersion(requested.hostVersion())) {
            throw new IllegalArgumentException(
                    "protected export chooser hook requires a reviewed chooser-redirect profile");
        }
        return new VerifiedProtectedExportHookInstaller(
                instrumentation,
                requested.exporterOwner(),
                requested.exportEntry(),
                requested.moc3Continuation(),
                requested.moc3Chooser(),
                requested.gatedContinuation(),
                requested.gatedChooser(),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                loadedClasses);
    }

    private static String requireExactExporterShape(
            final StaticSelector exporterOwner,
            final StaticSelector exportEntry,
            final StaticSelector moc3Continuation,
            final StaticSelector moc3Chooser,
            final StaticSelector gatedContinuation,
            final StaticSelector gatedChooser) {
        Objects.requireNonNull(exporterOwner, "exporterOwner");
        Objects.requireNonNull(exportEntry, "exportEntry");
        Objects.requireNonNull(moc3Continuation, "moc3Continuation");
        Objects.requireNonNull(moc3Chooser, "moc3Chooser");
        Objects.requireNonNull(gatedContinuation, "gatedContinuation");
        Objects.requireNonNull(gatedChooser, "gatedChooser");
        final String owner = exporterOwner.ownerInternalName();
        if (exporterOwner.kind() != StaticSelector.Kind.CLASS
                || !isPublicInstance(exportEntry)
                || !ownedBy(exportEntry, owner)
                || !isPrivateInstance(moc3Continuation)
                || !ownedBy(moc3Continuation, owner)
                || !isPrivateInstance(moc3Chooser)
                || !ownedBy(moc3Chooser, owner)
                || !isPrivateInstance(gatedContinuation)
                || !ownedBy(gatedContinuation, owner)
                || !isPrivateInstance(gatedChooser)
                || !ownedBy(gatedChooser, owner)) {
            throw new IllegalArgumentException(
                    "Verified protected-export selectors do not match the exact exporter shape.");
        }
        return VerifiedHookInstallerSupport.toBinaryName(owner);
    }

    private static boolean isPublicInstance(final StaticSelector selector) {
        return selector.kind() == StaticSelector.Kind.METHOD
                && (selector.requiredAccessFlags() & Modifier.PUBLIC) != 0
                && (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) != 0;
    }

    private static boolean isPrivateInstance(final StaticSelector selector) {
        return selector.kind() == StaticSelector.Kind.METHOD
                && (selector.requiredAccessFlags() & Modifier.PRIVATE) != 0
                && (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) != 0;
    }

    private static boolean ownedBy(final StaticSelector selector, final String owner) {
        return selector.ownerInternalName().equals(owner);
    }

    /**
     * Registers the transformer and retransforms an already-loaded exporter class.
     *
     * @return {@code true} only when the exporter bytes carry the redirect seam afterwards
     */
    public synchronized boolean install() {
        if (handle != null) {
            return true;
        }
        try {
            final var attempt = VerifiedInstall.install(spec, context);
            if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
                handle = ok.hook();
                return true;
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    @Override
    public synchronized void close() {
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
