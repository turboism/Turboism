package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.adapter.cubism.optimization.RuntimeTransformerLifecycle;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Installs and owns the exact native texture-atlas editor data-model capture transformer. */
public final class VerifiedTextureAtlasDataModelHookInstaller implements AutoCloseable {

    /** Capability id. */
    public static final String CAPABILITY_ID = "cubism.texture-atlas.data-model-hook";

    static final String INIT_ALIAS = "cubism.texture-atlas.model-image-list.init";
    static final String DATA_MODEL_ALIAS = "cubism.texture-atlas.model-image-list.data-model";

    private final Instrumentation instrumentation;
    private final String targetClassName;
    private final ClassLoader hostClassLoader;
    private final TextureAtlasDataModelTransformer transformer;
    private boolean installed;
    private boolean transformerRemoved;

    private VerifiedTextureAtlasDataModelHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector init,
            final StaticSelector dataModel,
            final ClassLoader hostClassLoader,
            final TextureAtlasDataModelCapture capture) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.targetClassName = init.ownerInternalName().replace('/', '.');
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (!init.ownerInternalName().equals(dataModel.ownerInternalName())) {
            throw new IllegalArgumentException("Texture-atlas hook selectors must share one owner.");
        }
        this.transformer = new TextureAtlasDataModelTransformer(
                init.ownerInternalName(),
                init.memberName(),
                init.descriptor(),
                hostClassLoader,
                dataModel.memberName(),
                dataModel.descriptor(),
                capture.key());
    }

    /**
     * Builds an installer after verifying that this host is one the data-model hook is authorized
     * for.
     *
     * <p>Admits an exact reviewed version whose profile covers the hook scope, checks the version's hook aliases against the
     * authorization contract, and requires both verified selectors to be instance methods sharing
     * a single owning class. Nothing is instrumented until {@link #install()} is called.
     *
     * @param instrumentation the JVM instrumentation used to retransform the host class
     * @param resolver the verified member resolver for the running Cubism version; must not be null
     * @param hostClassLoader the loader that owns the host class to transform
     * @param capture the destination the injected bytecode publishes the data model into; must
     *                not be null
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if the host version is unsupported, the capability is not
     *                                  authorized, the selectors are not instance methods, or
     *                                  they do not share one owner
     * @throws NullPointerException if {@code resolver} or {@code capture} is null
     */
    public static VerifiedTextureAtlasDataModelHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final TextureAtlasDataModelCapture capture) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        final VerifiedTextureAtlasSelectorContract.Profile profile = VerifiedTextureAtlasSelectorContract.profileFor(
                        verified.cubismVersion())
                .orElseThrow(
                        () -> new IllegalArgumentException("Texture-atlas data-model hook version is unsupported."));
        final Set<String> hookAliases = profile.hookAliases();
        if (!verified.authorizesFeature(
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID, CAPABILITY_ID, hookAliases)) {
            throw new IllegalArgumentException("Texture-atlas data-model hook is not authorized.");
        }
        final StaticSelector init = verified.verifiedSelector(INIT_ALIAS);
        final StaticSelector dataModel = verified.verifiedSelector(DATA_MODEL_ALIAS);
        if (init.kind() != StaticSelector.Kind.METHOD
                || dataModel.kind() != StaticSelector.Kind.METHOD
                || (init.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (dataModel.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified texture-atlas hook selectors must be instance methods.");
        }
        return new VerifiedTextureAtlasDataModelHookInstaller(
                instrumentation, init, dataModel, hostClassLoader, Objects.requireNonNull(capture, "capture"));
    }

    /**
     * Installs the transformer and retransforms the already-loaded target class, after which the
     * capture starts receiving data models.
     *
     * <p>Idempotent: a second call while installed returns without doing anything. If
     * retransformation fails the installer closes itself - removing the transformer and undoing
     * any transformation - before rethrowing, so a failed install leaves no partial hook.
     *
     * @throws IllegalStateException if the JVM does not support class retransformation, in which
     *                               case the installer stays uninstalled
     * @throws Exception if retransforming the target class fails
     */
    public synchronized void install() throws Exception {
        if (installed) return;
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("Class retransformation is unavailable.");
        }
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                return VerifiedTextureAtlasDataModelHookInstaller.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {}

            @Override
            public void weave() throws Exception {
                VerifiedTextureAtlasDataModelHookInstaller.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                VerifiedTextureAtlasDataModelHookInstaller.this.close();
            }
        });
    }

    private synchronized List<Class<?>> prepareAndRegister() {
        if (installed) {
            return List.of();
        }
        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
        installed = true;
        transformerRemoved = false;
        for (Class<?> loaded : LoadedClassIndex.snapshot(instrumentation).named(targetClassName)) {
            if (loaded.getClassLoader() == hostClassLoader && instrumentation.isModifiableClass(loaded)) {
                return List.of(loaded);
            }
        }
        return List.of();
    }

    private synchronized void weaveInline() throws Exception {
        try {
            final List<Class<?>> targets = prepareAndRegister();
            if (!targets.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, targets);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("Texture-atlas hook installation failed.", failure);
        }
    }

    @Override
    public synchronized void close() {
        if (!installed) return;
        if (!transformerRemoved) {
            if (!instrumentation.removeTransformer(transformer)) {
                throw new IllegalStateException("Texture-atlas transformer removal was not acknowledged.");
            }
            transformerRemoved = true;
        }
        final List<Class<?>> restore = new ArrayList<>();
        for (Class<?> loaded : LoadedClassIndex.snapshot(instrumentation).named(targetClassName)) {
            if (loaded.getClassLoader() == hostClassLoader && instrumentation.isModifiableClass(loaded)) {
                restore.add(loaded);
            }
        }
        BatchRetransform.restoreOrDefer(
                instrumentation,
                restore,
                () -> {
                    synchronized (VerifiedTextureAtlasDataModelHookInstaller.this) {
                        installed = false;
                    }
                },
                failure -> new IllegalStateException("Texture-atlas hook restoration failed.", failure));
    }
}
