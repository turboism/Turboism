package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.cursor.CursorValidationElisionBridge;
import dev.turboism.adapter.cubism.optimization.cursor.CursorValidationElisionTarget;
import dev.turboism.adapter.cubism.optimization.cursor.CursorValidationElisionTransformer;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTarget;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.VerifiedHookHandle;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSource;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostClassCache;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified AWT cursor-validation and pointer-bounds elision weave.
 */
public final class VerifiedCursorValidationElisionInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.input.cursor-validation-elision";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 2;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 2;

    private static final int EXPECTED_SITES = 5;

    private static final URI JRT_ROOT_URI = URI.create("jrt:/");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    CursorValidationElisionTarget::forReviewedVersion,
                    List.of(InputPathElisionTarget.OWNER),
                    List.of(new ReviewedHostContract.MethodSignatureSpec(
                            InputPathElisionTarget.OWNER,
                            InputPathElisionTarget.CURSOR_METHOD,
                            InputPathElisionTarget.CURSOR_DESCRIPTOR)),
                    HOOK_ID);

    private final InstallContext context;
    private final VerifiedHookHandle<CursorValidationElisionTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("cursor validation elision")));

    /**
     * Creates a new {@code VerifiedCursorValidationElisionInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedCursorValidationElisionInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Admits a Cubism host archive whose UI cursor seam matches a reviewed contract.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    static final WeavePlan<CursorValidationElisionTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedCursorValidationElisionInstaller::targets, VerifiedCursorValidationElisionInstaller::sitesProven);

    private WeaveSpec<CursorValidationElisionTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "cursor validation elision",
                VerifiedCursorValidationElisionInstaller::resolve,
                PLAN,
                (contract, launch) -> {
                    final CursorValidationElisionBridge bridge = new CursorValidationElisionBridge();
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<CursorValidationElisionTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, CursorValidationElisionTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final CursorValidationElisionTarget contract, final WeaveSource source)
            throws Exception {
        final byte[] containerReference = readJrtBytes(CursorValidationElisionTarget.CONTAINER_JRT_PATH);
        final byte[] componentReference = readJrtBytes(CursorValidationElisionTarget.COMPONENT_JRT_PATH);
        final Class<?> containerClass = HostClassCache.load(
                null, VerifiedHookInstallerSupport.toBinaryName(CursorValidationElisionTarget.CONTAINER_OWNER), false);
        final Class<?> componentClass = HostClassCache.load(
                null, VerifiedHookInstallerSupport.toBinaryName(CursorValidationElisionTarget.COMPONENT_OWNER), false);
        VerifiedHookInstallerSupport.attestJdkClass(
                containerClass, "cursor validation elision JDK target attestation failed: " + containerClass.getName());
        VerifiedHookInstallerSupport.attestJdkClass(
                componentClass, "cursor validation elision JDK target attestation failed: " + componentClass.getName());
        final CursorValidationElisionTransformer transformer =
                new CursorValidationElisionTransformer(containerReference, componentReference);
        return List.of(
                new WeaveTarget(
                        containerClass, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(
                        componentClass, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites = targets.get(0)
                .transformer(CursorValidationElisionTransformer.class)
                .sites();
        return sites == EXPECTED_SITES ? null : "sites=" + sites;
    }

    private static byte[] readJrtBytes(final String path) throws IOException {
        return Files.readAllBytes(FileSystems.getFileSystem(JRT_ROOT_URI).getPath(path));
    }

    /**
     * Admission for one launch, including the reviewed generation the compatibility binding declared.
     *
     * <p>The generation branch reaches the same resolution {@link #resolve} performs, so a
     * compatibility-bound host is admitted exactly when this installer could bind its contract. The
     * shared gate runs first, so a refused launch never opens the artifact.</p>
     *
     * @param context the launch facts for this attempt
     * @return whether the installer's reviewed contract admits the host
     */
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedCursorValidationElisionInstaller::resolve);
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context);
    }

    @Override
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    @Override
    public synchronized void close() {
        handle.close();
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }
}
