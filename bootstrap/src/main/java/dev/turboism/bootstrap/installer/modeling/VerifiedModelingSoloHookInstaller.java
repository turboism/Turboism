package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.modeling.ModelingSoloHookTransformer;
import dev.turboism.adapter.cubism.modeling.NativeModelingSoloBridge;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Owns the verified {@link ModelingSoloHookTransformer} and its reversible
 * {@link NativeModelingSoloBridge} lifecycle.
 */
public final class VerifiedModelingSoloHookInstaller implements AutoCloseable {

    private static final String UPDATE_SOLO_STATE_ALIAS = "cubism.modeling-solo.modeling-view.update-solo-state";
    private static final String SET_SOLO_ALIAS = "cubism.modeling-solo.modeling-view.set-solo";
    private static final String SET_SOLO_MASK_COLOR_ALIAS = "cubism.modeling-solo.modeling-view.set-solo-mask-color";
    private static final String SET_APPLY_OPACITY_ALIAS = "cubism.modeling-solo.modeling-view.set-enable-apply-opacity";
    private static final String SET_APPLY_COLOR_ALIAS = "cubism.modeling-solo.modeling-view.set-enable-apply-color";

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;
    private final String targetBinaryClassName;

    /**
     * Creates a new {@code VerifiedModelingSoloHookInstaller} from a verified {@code modeling-solo}
     * slice resolver.
     *
     * @param instrumentation JVM instrumentation handle
     * @param soloResolver verified {@code modeling-solo} slice resolver
     * @param hostClassLoader verified host classloader
     * @param handler callback handler receiving solo state update notifications
     * @param loadedClasses shared loaded-class index
     */
    public VerifiedModelingSoloHookInstaller(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver soloResolver,
            final ClassLoader hostClassLoader,
            final NativeModelingSoloBridge.Handler handler,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(soloResolver, "soloResolver");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(handler, "handler");

        if (!soloResolver.hasAlias(UPDATE_SOLO_STATE_ALIAS)) {
            throw new IllegalStateException(
                    "Verified modeling-solo slice is missing selector: " + UPDATE_SOLO_STATE_ALIAS);
        }
        if (!soloResolver.hasAlias(SET_SOLO_ALIAS)) {
            throw new IllegalStateException("Verified modeling-solo slice is missing selector: " + SET_SOLO_ALIAS);
        }
        if (!soloResolver.hasAlias(SET_SOLO_MASK_COLOR_ALIAS)) {
            throw new IllegalStateException(
                    "Verified modeling-solo slice is missing selector: " + SET_SOLO_MASK_COLOR_ALIAS);
        }
        final StaticSelector updateSoloState = soloResolver.verifiedSelector(UPDATE_SOLO_STATE_ALIAS);
        final StaticSelector setSolo = soloResolver.verifiedSelector(SET_SOLO_ALIAS);
        final StaticSelector setSoloMaskColor = soloResolver.verifiedSelector(SET_SOLO_MASK_COLOR_ALIAS);
        final StaticSelector setApplyOpacity = soloResolver.hasAlias(SET_APPLY_OPACITY_ALIAS)
                ? soloResolver.verifiedSelector(SET_APPLY_OPACITY_ALIAS)
                : null;
        final StaticSelector setApplyColor = soloResolver.hasAlias(SET_APPLY_COLOR_ALIAS)
                ? soloResolver.verifiedSelector(SET_APPLY_COLOR_ALIAS)
                : null;

        final ModelingSoloHookTransformer transformer = new ModelingSoloHookTransformer(
                hostClassLoader, updateSoloState, setSolo, setSoloMaskColor, setApplyOpacity, setApplyColor);
        this.targetBinaryClassName = VerifiedHookInstallerSupport.toBinaryName(transformer.targetClassName());
        final AtomicReference<Registration> bridgeRegistration = new AtomicReference<>();

        this.spec = WeaveSpec.forLazyTargets(
                "cubism.modeling-solo",
                "Modeling solo",
                List.of(targetBinaryClassName),
                () -> List.of(transformer),
                () -> bridgeRegistration.set(NativeModelingSoloBridge.install(handler)),
                () -> {
                    final Registration reg = bridgeRegistration.getAndSet(null);
                    if (reg != null) {
                        reg.close();
                    }
                },
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Modeling solo retransformation is unavailable")
                        .restoreFailureMessage("Modeling solo hook restoration failed")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /**
     * Returns the binary class name of the instrumented modeling view target.
     *
     * @return binary class name
     */
    public String targetBinaryClassName() {
        return targetBinaryClassName;
    }

    /** Installs the bridge, registers the transformer, and retransforms loaded targets. */
    public synchronized void install() {
        if (handle != null) {
            return;
        }
        try {
            final var attempt = VerifiedInstall.install(spec, context);
            if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
                handle = ok.hook();
            }
        } catch (Exception failure) {
            if (failure instanceof IllegalStateException ise
                    && "Modeling solo hook installation failed".equals(ise.getMessage())) {
                throw ise;
            }
            throw new IllegalStateException("Modeling solo hook installation failed", failure);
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
