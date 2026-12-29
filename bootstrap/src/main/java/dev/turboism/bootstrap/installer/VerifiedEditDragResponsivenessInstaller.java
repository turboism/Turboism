package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessBridge;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTransformer;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.VerifiedHookHandle;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSource;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Verified admission, dependency verification, bytecode weaving, and restoration for edit drag
 * responsiveness optimizations.
 */
public final class VerifiedEditDragResponsivenessInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = VerifiedWarpDeformEditAccelerationInstaller.HOOK_ID;

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = EditDragResponsivenessTarget.EXPECTED_MATCHES;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = EditDragResponsivenessTarget.EXPECTED_OWNERS;

    private static final String FEATURE_NAME = "edit drag responsiveness";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("edit drag responsiveness");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    EditDragResponsivenessTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.targetClasses());
                        owners.add(EditDragResponsivenessTarget.CANVAS_WIDGET_OWNER);
                        owners.add(EditDragResponsivenessTarget.CANVAS_DISPLAY_OWNER);
                        owners.add(EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER);
                        owners.add(EditDragResponsivenessTarget.MOUSE_DELEGATE_OWNER);
                        owners.add(EditDragResponsivenessTarget.WIDGET_OWNER);
                        owners.add(EditDragResponsivenessTarget.CURSOR_OWNER);
                        owners.add(EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER);
                        owners.add(EditDragResponsivenessTarget.INSPECTOR_INTERNAL_OWNER);
                        owners.add(EditDragResponsivenessTarget.DEFORMER_SELECTOR_OWNER);
                        owners.add(EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER);
                        return owners;
                    },
                    ignored -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER,
                                    EditDragResponsivenessTarget.MOUSE_DRAGGED_METHOD,
                                    EditDragResponsivenessTarget.MOUSE_EVENT_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER,
                                    EditDragResponsivenessTarget.UPDATE_METHOD,
                                    EditDragResponsivenessTarget.UPDATE_DELAY_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER,
                                    EditDragResponsivenessTarget.UPDATE_METHOD,
                                    EditDragResponsivenessTarget.UPDATE_DEFORMER_DESCRIPTOR)),
                    EditDragResponsivenessTarget::targetClasses);

    private final InstallContext context;
    private EditDragResponsivenessBridge bridge;
    private final VerifiedHookHandle<EditDragResponsivenessTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedEditDragResponsivenessInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedEditDragResponsivenessInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Admits a host archive whose target classes and method signatures match a reviewed contract.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested)
            throws IOException {
        return admitted(artifact, config, requested, Runtime.version().feature());
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvmFeature the jvmFeature
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvmFeature)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                jvmFeature,
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedEditDragResponsivenessInstaller::resolve);
    }

    private static Optional<EditDragResponsivenessTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, EditDragResponsivenessTarget::forReviewedVersion);
    }

    static final WeavePlan<EditDragResponsivenessTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedEditDragResponsivenessInstaller::targets, VerifiedEditDragResponsivenessInstaller::sitesProven);

    private WeaveSpec<EditDragResponsivenessTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedEditDragResponsivenessInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    bridge = new EditDragResponsivenessBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final EditDragResponsivenessTarget target, final WeaveSource source)
            throws Exception {
        verifyDependencies(source);
        final List<Class<?>> loadedClasses =
                new ArrayList<>(target.targetClasses().size());
        final Map<String, byte[]> references = new LinkedHashMap<>();
        for (final String internalName : target.targetClasses()) {
            final Class<?> loaded = source.load(internalName);
            loadedClasses.add(loaded);
            references.put(internalName, source.referenceBytes(loaded));
        }
        final byte[] widgetRef = references.get(EditDragResponsivenessTarget.WIDGET_OWNER);
        final List<String> cursorComposedShape =
                widgetRef == null ? null : InputPathElisionTransformer.composedCursorShape(widgetRef);
        final EditDragResponsivenessTransformer transformer = new EditDragResponsivenessTransformer(
                source.loader(), source.artifact(), references, target, cursorComposedShape);
        final List<WeaveTarget> weaveTargets = new ArrayList<>(loadedClasses.size());
        for (int index = 0; index < loadedClasses.size(); index++) {
            final String internalName = target.targetClasses().get(index);
            final Class<?> loaded = loadedClasses.get(index);
            weaveTargets.add(WeaveTarget.single(
                    loaded, transformer, 1, () -> transformer.matchesFor(internalName), transformer::failure));
        }
        return weaveTargets;
    }

    private static void verifyDependencies(final WeaveSource source) throws Exception {
        source.load(EditDragResponsivenessTarget.CANVAS_WIDGET_OWNER);
        final Class<?> displayClass = source.load(EditDragResponsivenessTarget.CANVAS_DISPLAY_OWNER);
        HostMemberVerifier.requireField(
                displayClass,
                EditDragResponsivenessTarget.DISPLAY_CANVAS_FIELD,
                EditDragResponsivenessTarget.DISPLAY_CANVAS_FIELD_DESCRIPTOR);
        final Class<?> listenerClass = source.load(EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER);
        HostMemberVerifier.requireMethod(
                listenerClass,
                EditDragResponsivenessTarget.MOUSE_DRAGGED_METHOD,
                EditDragResponsivenessTarget.MOUSE_EVENT_DESCRIPTOR);
        HostMemberVerifier.requireField(
                listenerClass,
                EditDragResponsivenessTarget.LISTENER_DELEGATE_FIELD,
                EditDragResponsivenessTarget.LISTENER_DELEGATE_DESCRIPTOR);
        HostMemberVerifier.requireField(
                listenerClass,
                EditDragResponsivenessTarget.LISTENER_SESSION_FIELD,
                EditDragResponsivenessTarget.LISTENER_SESSION_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.MOUSE_DELEGATE_OWNER),
                EditDragResponsivenessTarget.DELEGATE_WIDGET_METHOD,
                EditDragResponsivenessTarget.DELEGATE_WIDGET_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.WIDGET_OWNER),
                EditDragResponsivenessTarget.GET_COMPONENT_METHOD,
                EditDragResponsivenessTarget.GET_COMPONENT_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.CURSOR_OWNER),
                EditDragResponsivenessTarget.GET_CURSOR_METHOD,
                EditDragResponsivenessTarget.GET_CURSOR_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER),
                EditDragResponsivenessTarget.UPDATE_METHOD,
                EditDragResponsivenessTarget.UPDATE_DELAY_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.INSPECTOR_INTERNAL_OWNER),
                EditDragResponsivenessTarget.INSPECTOR_INTERNAL_METHOD,
                EditDragResponsivenessTarget.UPDATE_DELAY_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.DEFORMER_SELECTOR_OWNER),
                EditDragResponsivenessTarget.UPDATE_WIDGET_METHOD,
                EditDragResponsivenessTarget.VOID_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                source.load(EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER),
                EditDragResponsivenessTarget.UPDATE_METHOD,
                EditDragResponsivenessTarget.UPDATE_DEFORMER_DESCRIPTOR);
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final EditDragResponsivenessTransformer transformer =
                targets.get(0).transformer(EditDragResponsivenessTransformer.class);
        final int actual = transformer.sites();
        final int expected = transformer.expectedTotalSites();
        return actual == expected ? null : VerifiedInstall.SITES_PREFIX + actual + "/" + expected;
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    /**
     * Executes {@code snapshot}.
     *
     * @return the result
     */
    public synchronized Map<String, Long> snapshot() {
        return bridge == null ? Map.of() : bridge.snapshot();
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }

    @Override
    public synchronized void close() {
        handle.close();
    }
}
