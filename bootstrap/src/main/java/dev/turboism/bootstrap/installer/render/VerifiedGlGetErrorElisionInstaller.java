package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTarget;
import dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeFactory;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Exact glGetError-elision admission and restoration for the test-only timing-leg experiment. One host
 * class is rewritten: the shader helper owning the unconditional error-check marker.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}. Its admission row never consults the startup
 * policy — the sole switch is {@code -Dturboism.validation.glGetErrorElision=true} — and it publishes
 * the composed method shape only after the rewrite is verified, then withdraws it before the
 * restoration capture so bytes that stay elided are no longer claimed as ours.</p>
 */
public final class VerifiedGlGetErrorElisionInstaller implements AutoCloseable {

    /** The one switch of this test-only experiment; not a policy id. */
    public static final String HOOK_ID = "TURBOISM_GL_ERROR_ELISION";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    /** Publishes the composed method shape only after the weave is proven, and withdraws it before the capture. */
    private static final WeaveEffects<GlGetErrorElisionTarget> EFFECTS = new WeaveEffects<GlGetErrorElisionTarget>() {
        @Override
        public void confirmed(final VerifiedInstall<GlGetErrorElisionTarget> hook) {
            GlGetErrorElisionTransformer.markInstalled(
                    hook.context().hostLoader(), hook.contract().owner());
        }

        @Override
        public void withdrawn(final VerifiedInstall<GlGetErrorElisionTarget> hook) {
            GlGetErrorElisionTransformer.clearInstalled(
                    hook.context().hostLoader(), hook.contract().owner());
        }
    };

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<GlGetErrorElisionTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            "glGetError elision",
            VerifiedGlGetErrorElisionInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedGlGetErrorElisionInstaller::targets, VerifiedGlGetErrorElisionInstaller::unelided),
            BridgeFactory.none(),
            EFFECTS);

    private final InstallContext context;
    private final VerifiedHookHandle<GlGetErrorElisionTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalArgumentException("glGetError elision unsupported host artifact"));

    /**
     * Creates a new {@code VerifiedGlGetErrorElisionInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedGlGetErrorElisionInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        context = InstallContext.of(instrumentation, artifact, loader);
    }

    private static Optional<GlGetErrorElisionTarget> resolve(final InstallContext context) throws Exception {
        return context.hostProfile(GlGetErrorElisionTarget::of, GlGetErrorElisionTarget::forReviewedVersion);
    }

    /** The experiment declares exactly one target, so the post-check reads that one. */
    private static String unelided(final List<WeaveTarget> targets) {
        return targets.get(0).transformer(GlGetErrorElisionTransformer.class).elided() < 1
                ? "no glGetError call site was elided"
                : null;
    }

    private static List<WeaveTarget> targets(final GlGetErrorElisionTarget target, final WeaveSource source)
            throws Exception {
        final var transformer = new GlGetErrorElisionTransformer(
                source.loader(), source.artifact(), source.referenceBytes(target.owner()), target);
        return List.of(source.target(target.owner(), transformer, 1, transformer::matches, transformer::failure));
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalArgumentException when the artifact is not a reviewed glGetError-elision host
     * @throws Exception when registration, retransformation or the elision proof fails
     */
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(SPEC, context));
    }

    /**
     * Returns the replaced {@code glGetError} site count for the install marker log.
     *
     * @return the result
     */
    public int elided() {
        return handle.get()
                .targets()
                .get(0)
                .transformer(GlGetErrorElisionTransformer.class)
                .elided();
    }

    /**
     * Returns the reviewed owner/method/descriptor for the install marker log.
     *
     * @return the result
     */
    public String targetDescription() {
        final GlGetErrorElisionTarget target = handle.get().contract();
        return target.owner() + "." + target.method() + target.descriptor();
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
