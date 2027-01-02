package dev.turboism.bootstrap.installer.export;

import dev.turboism.adapter.cubism.bytecode.export.ExportSettingsNativeMethodTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.exportsettings.host.ExportSettingsHostProfile;
import dev.turboism.exportsettings.host.NativeExportSettingsDialogBridge;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Thin, reversible installer for the exact Export Settings transformer.
 *
 * <p>This class consumes an already verified resolver or exact selector tuple. It does
 * not create a verification record, infer host readiness from static selectors, or wire
 * itself into global startup scheduling.</p>
 */
public final class VerifiedExportSettingsHookInstaller implements AutoCloseable {
    static final String DIALOG_OWNER_ALIAS = ExportSettingsHostProfile.DIALOG_OWNER_ALIAS;
    static final String DIALOG_CONSTRUCTOR_ALIAS = ExportSettingsHostProfile.DIALOG_CONSTRUCTOR_ALIAS;
    static final String DIALOG_SHOW_ALIAS = ExportSettingsHostProfile.DIALOG_SHOW_ALIAS;
    static final String DIALOG_CONTENT_BUILDER_ALIAS = ExportSettingsHostProfile.DIALOG_CONTENT_BUILDER_ALIAS;
    static final String DIALOG_WINDOW_FIELD_ALIAS = ExportSettingsHostProfile.DIALOG_WINDOW_FIELD_ALIAS;
    static final String WINDOW_CLASS_ALIAS = ExportSettingsHostProfile.WINDOW_CLASS_ALIAS;
    static final String WINDOW_JDIALOG_ALIAS = ExportSettingsHostProfile.WINDOW_JDIALOG_ALIAS;

    /**
     * Executes {@code supportsExactCubismVersion}.
     *
     * @param version the version
     * @return the result
     */
    public static boolean supportsExactCubismVersion(final String version) {
        return ExportSettingsHostProfile.supportsHostVersion(version);
    }

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;
    private Registration bridge;

    /**
     * Transformer-only installer: it owns no runtime bridge, so the resolver-based seam and the
     * focused selector-shape tests exercise bytecode transformation in isolation.
     * @param instrumentation the instrumentation
     * @param owner the owner
     * @param constructor the constructor
     * @param show the show
     * @param contentBuilder the contentBuilder
     * @param windowField the windowField
     * @param windowClass the windowClass
     * @param jdialog the jdialog
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedExportSettingsHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector owner,
            final StaticSelector constructor,
            final StaticSelector show,
            final StaticSelector contentBuilder,
            final StaticSelector windowField,
            final StaticSelector windowClass,
            final StaticSelector jdialog,
            final ClassLoader hostClassLoader) {
        this(
                instrumentation,
                owner,
                constructor,
                show,
                contentBuilder,
                windowField,
                windowClass,
                jdialog,
                hostClassLoader,
                null);
    }

    /**
     * Installer that additionally owns the export-settings bridge.
     *
     * <p>The bridge publishes loader-neutral JDK callbacks that transformed host bytecode calls. It
     * is installed before the transformer is registered and dropped only after {@link #close()} has
     * restored the original host bytes, so transformed code can never call a removed callback.</p>
     *
     * @param bridgeHandler runtime policy handler, or {@code null} for a transformer-only install
     * @param instrumentation the instrumentation
     * @param owner the owner
     * @param constructor the constructor
     * @param show the show
     * @param contentBuilder the contentBuilder
     * @param windowField the windowField
     * @param windowClass the windowClass
     * @param jdialog the jdialog
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedExportSettingsHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector owner,
            final StaticSelector constructor,
            final StaticSelector show,
            final StaticSelector contentBuilder,
            final StaticSelector windowField,
            final StaticSelector windowClass,
            final StaticSelector jdialog,
            final ClassLoader hostClassLoader,
            final NativeExportSettingsDialogBridge.Handler bridgeHandler) {
        this(
                instrumentation,
                owner,
                constructor,
                show,
                contentBuilder,
                windowField,
                windowClass,
                jdialog,
                hostClassLoader,
                bridgeHandler,
                null);
    }

    private VerifiedExportSettingsHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector owner,
            final StaticSelector constructor,
            final StaticSelector show,
            final StaticSelector contentBuilder,
            final StaticSelector windowField,
            final StaticSelector windowClass,
            final StaticSelector jdialog,
            final ClassLoader hostClassLoader,
            final NativeExportSettingsDialogBridge.Handler bridgeHandler,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final String targetClassName =
                requireExactDialogShape(owner, constructor, show, contentBuilder, windowField, windowClass, jdialog);
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final ExportSettingsNativeMethodTransformer transformer = new ExportSettingsNativeMethodTransformer(
                owner.ownerInternalName(),
                contentBuilder.memberName(),
                contentBuilder.descriptor(),
                show.memberName(),
                show.descriptor(),
                windowField.memberName(),
                windowField.descriptor(),
                windowClass.ownerInternalName(),
                jdialog.memberName(),
                jdialog.descriptor(),
                hostClassLoader);
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.export-settings",
                "Verified export settings hook",
                Set.of(targetClassName),
                () -> List.of(transformer),
                bridgeHandler != null ? () -> bind(bridgeHandler) : () -> {},
                this::uninstallBridge,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Class retransformation is unavailable.")
                        .restoreFailureMessage("Verified export settings hook restoration failed")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /**
     * Publishes the native export-settings dialog bridge once the runtime authority is available.
     *
     * @param handler runtime export-settings policy
     */
    public synchronized void bind(final NativeExportSettingsDialogBridge.Handler handler) {
        final NativeExportSettingsDialogBridge.Handler activeHandler = Objects.requireNonNull(handler, "handler");
        uninstallBridge();
        bridge = NativeExportSettingsDialogBridge.install(activeHandler);
    }

    private synchronized void uninstallBridge() {
        if (bridge != null) {
            bridge.close();
            bridge = null;
        }
    }

    /**
     * Executes {@code fromVerifiedResolver}.
     *
     * @param instrumentation the instrumentation
     * @param resolver the resolver
     * @param hostClassLoader the hostClassLoader
     * @return the result
     */
    public static VerifiedExportSettingsHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        final VerifiedMemberResolver requested = Objects.requireNonNull(resolver, "resolver");
        final ClassLoader requestedLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (!supportsExactCubismVersion(requested.cubismVersion())) {
            throw new IllegalArgumentException("export settings hook requires a reviewed export-settings profile");
        }
        if (requested.hostClassLoader() != requestedLoader) {
            throw new IllegalArgumentException("verified export settings host loader does not match");
        }
        return new VerifiedExportSettingsHookInstaller(
                instrumentation,
                requireSelector(requested, DIALOG_OWNER_ALIAS),
                requireSelector(requested, DIALOG_CONSTRUCTOR_ALIAS),
                requireSelector(requested, DIALOG_SHOW_ALIAS),
                requireSelector(requested, DIALOG_CONTENT_BUILDER_ALIAS),
                requireSelector(requested, DIALOG_WINDOW_FIELD_ALIAS),
                requireSelector(requested, WINDOW_CLASS_ALIAS),
                requireSelector(requested, WINDOW_JDIALOG_ALIAS),
                requestedLoader);
    }

    /**
     * Builds the production installer from a reviewed host profile.
     *
     * <p>The profile carries only exact reviewed selectors, and the profile table is the same
     * admission the resolver seam enforces, so an unreviewed build cannot be
     * transformed through this path. The handler is the runtime policy the transformed dialog calls
     * back into; it is required here, because a transformer without its bridge would leave the host
     * calling a callback that does not exist.</p>
     *
     * @param instrumentation JVM instrumentation of the running Editor
     * @param profile reviewed selectors for the loaded host artifact
     * @param handler runtime export-settings policy
     * @param hostClassLoader loader that owns the host dialog classes
     * @return an uninstalled installer; callers must call {@link #install()}
     * @throws IllegalArgumentException if the profile is not the exact supported release
     */
    public static VerifiedExportSettingsHookInstaller fromHostProfile(
            final Instrumentation instrumentation,
            final ExportSettingsHostProfile profile,
            final NativeExportSettingsDialogBridge.Handler handler,
            final ClassLoader hostClassLoader) {
        final ExportSettingsHostProfile requested = Objects.requireNonNull(profile, "profile");
        if (!supportsExactCubismVersion(requested.hostVersion())) {
            throw new IllegalArgumentException("export settings hook requires a reviewed export-settings profile");
        }
        return new VerifiedExportSettingsHookInstaller(
                instrumentation,
                requested.dialogOwner(),
                requested.dialogConstructor(),
                requested.dialogShow(),
                requested.dialogContentBuilder(),
                requested.dialogWindowField(),
                requested.windowClass(),
                requested.windowJDialog(),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                Objects.requireNonNull(handler, "handler"),
                null);
    }

    /**
     * Builds an installer for early ({@code HOST_RESOLVED}) transformer installation without
     * publishing the native dialog bridge until
     * {@link #bind(NativeExportSettingsDialogBridge.Handler)} runs.
     *
     * @param instrumentation JVM instrumentation of the running Editor
     * @param profile reviewed selectors for the loaded host artifact
     * @param hostClassLoader loader that owns the host dialog classes
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @return an uninstalled installer; callers must call {@link #install()}
     * @throws IllegalArgumentException if the profile is not the exact supported release
     */
    public static VerifiedExportSettingsHookInstaller fromHostProfileForEarlyInstall(
            final Instrumentation instrumentation,
            final ExportSettingsHostProfile profile,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        final ExportSettingsHostProfile requested = Objects.requireNonNull(profile, "profile");
        if (!supportsExactCubismVersion(requested.hostVersion())) {
            throw new IllegalArgumentException("export settings hook requires a reviewed export-settings profile");
        }
        return new VerifiedExportSettingsHookInstaller(
                instrumentation,
                requested.dialogOwner(),
                requested.dialogConstructor(),
                requested.dialogShow(),
                requested.dialogContentBuilder(),
                requested.dialogWindowField(),
                requested.windowClass(),
                requested.windowJDialog(),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                null,
                loadedClasses);
    }

    private static String requireExactDialogShape(
            final StaticSelector owner,
            final StaticSelector constructor,
            final StaticSelector show,
            final StaticSelector contentBuilder,
            final StaticSelector windowField,
            final StaticSelector windowClass,
            final StaticSelector jdialog) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(constructor, "constructor");
        Objects.requireNonNull(show, "show");
        Objects.requireNonNull(contentBuilder, "contentBuilder");
        Objects.requireNonNull(windowField, "windowField");
        Objects.requireNonNull(windowClass, "windowClass");
        Objects.requireNonNull(jdialog, "jdialog");
        final String expectedWindowDescriptor = "L" + windowClass.ownerInternalName() + ";";
        if (owner.kind() != StaticSelector.Kind.CLASS
                || constructor.kind() != StaticSelector.Kind.CONSTRUCTOR
                || !constructor.ownerInternalName().equals(owner.ownerInternalName())
                || show.kind() != StaticSelector.Kind.METHOD
                || (show.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || contentBuilder.kind() != StaticSelector.Kind.METHOD
                || (contentBuilder.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || windowField.kind() != StaticSelector.Kind.FIELD
                || (windowField.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || !windowField.ownerInternalName().equals(owner.ownerInternalName())
                || !windowField.descriptor().equals(expectedWindowDescriptor)
                || windowClass.kind() != StaticSelector.Kind.CLASS
                || jdialog.kind() != StaticSelector.Kind.METHOD
                || (jdialog.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || !jdialog.ownerInternalName().equals(windowClass.ownerInternalName())) {
            throw new IllegalArgumentException(
                    "Verified export settings selectors do not match the exact dialog shape.");
        }
        return VerifiedHookInstallerSupport.toBinaryName(owner.ownerInternalName());
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
        }
    }

    @Override
    public synchronized void close() {
        if (handle == null) {
            return;
        }
        handle.close();
        handle = null;
    }

    private static StaticSelector requireSelector(final VerifiedMemberResolver resolver, final String alias) {
        return Objects.requireNonNull(resolver.verifiedSelector(alias), alias);
    }
}
