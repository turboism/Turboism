package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.modeling.ModelingSoloHookTransformer;
import dev.turboism.adapter.cubism.modeling.NativeModelingSoloBridge;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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

    private final HookInstallSession session;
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

        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, List.of(targetBinaryClassName))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(() -> bridgeRegistration.set(NativeModelingSoloBridge.install(handler)), () -> {
                    final Registration reg = bridgeRegistration.getAndSet(null);
                    if (reg != null) {
                        reg.close();
                    }
                })
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("Modeling solo retransformation is unavailable")
                .installFailureMessage("Modeling solo hook installation failed")
                .restoreFailureMessage("Modeling solo hook restoration failed")
                .build();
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
    public void install() {
        session.installWrapped();
    }

    @Override
    public void close() {
        session.close();
    }
}
