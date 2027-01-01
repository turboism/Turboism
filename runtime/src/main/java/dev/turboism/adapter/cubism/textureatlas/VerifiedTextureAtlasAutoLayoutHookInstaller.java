package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.adapter.cubism.optimization.RuntimeTransformerLifecycle;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import java.lang.instrument.Instrumentation;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Installs and owns the exact native texture-atlas automatic-layout entry transformer. */
public final class VerifiedTextureAtlasAutoLayoutHookInstaller implements AutoCloseable {

    /** Capability id. */
    public static final String CAPABILITY_ID = "cubism.texture-atlas.auto-layout-hook";
    /** Callback key. */
    public static final String CALLBACK_KEY = "dev.turboism.texture-atlas.auto-layout.runtime-ingress";

    static final String AUTO_LAYOUT_ALIAS = "cubism.texture-atlas.auto-layout.invoke";
    static final String DIALOG_INIT_ALIAS = "cubism.texture-atlas.dialog.init";
    static final String DIALOG_INGRESS_KEY = "dev.turboism.texture-atlas.auto-layout.dialog-ingress";
    static final String STATISTICS_VIEW_INIT_ALIAS = "cubism.texture-atlas.statistics.view-init";
    static final String STATISTICS_INGRESS_KEY = "dev.turboism.texture-atlas.statistics.ingress";
    private static final String SCALE_LOCK_PAINT_KEY = "dev.turboism.texture-atlas.scale-lock.paint";

    /** Lifecycle outcome of one {@link #install()} call. */
    public enum Installation {
        /** The automatic-layout target class was already loaded and was rewritten during this call. */
        RETRANSFORMED,
        /**
         * The transformer is registered, but the target class was not loaded yet. The host class is
         * rewritten when it loads; nothing has been rewritten at this point.
         */
        ARMED_NOT_LOADED
    }

    private final Instrumentation instrumentation;
    private final String targetClassName;
    private final ClassLoader hostClassLoader;
    private final VerifiedMemberResolver resolver;
    private final TextureAtlasAutoLayoutTransformer transformer;
    private final TextureAtlasAutoLayoutDialogTransformer dialogTransformer;
    private final TextureAtlasAutoLayoutDialogTransformer statisticsTransformer;
    private final java.util.function.Consumer<Object> dialogIngress;
    private final TextureAtlasAutoLayoutDialogContributor dialogContributor;
    private final java.util.function.Consumer<Object> statisticsIngress;
    private final RuntimeTextureAtlasEditorUi editorUi;
    private final AtomicBoolean installed = new AtomicBoolean(false);
    private final TextureAtlasNativeInvocationCoordinator nativeInvocations;
    private final BooleanSupplier dispatch;
    private final java.util.function.Predicate<Object> ingress;
    private volatile Class<?> transformedClass;
    private volatile Class<?> transformedDialogClass;
    private volatile Class<?> transformedStatisticsClass;
    private final String dialogOwnerName;
    private TextureAtlasScaleLocks scaleLocks;
    private ProjectFileLifecycleCoordinator scaleLockLifecycle;
    private Consumer<ProjectFileOperationResult> scaleLockCompletion;
    private TextureAtlasScaleLockEditor scaleLockEditor;
    private VerifiedTextureAtlasNativeInvocationAdapter scaleLockAdapter;
    private TextureAtlasAutoLayoutDialogTransformer scaleLockTransformer;
    private java.util.function.BiConsumer<Object, Object> scaleLockPaint;
    private java.util.function.Predicate<Object> scaleLockVeto;
    private java.util.function.Predicate<Object> lifecycleVeto;
    private Class<?> transformedScaleLockClass;
    private Class<?> stagedScaleLockTarget;
    private Class<?> stagedCoreTarget;
    private Class<?> stagedDialogTarget;
    private Class<?> stagedStatisticsTarget;

    private VerifiedTextureAtlasAutoLayoutHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector entry,
            final ClassLoader hostClassLoader,
            final VerifiedMemberResolver resolverForConstructor,
            final TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final BooleanSupplier dispatch,
            final RuntimeTextureAtlasEditorUi editorUi,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry algorithmRegistry,
            final Locale effectiveLocale) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.targetClassName = entry.ownerInternalName().replace('/', '.');
        final StaticSelector dialog = resolverForConstructor.verifiedSelector(DIALOG_INIT_ALIAS);
        this.dialogOwnerName = dialog.ownerInternalName().replace('/', '.');
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.resolver = Objects.requireNonNull(resolverForConstructor, "resolver");
        this.nativeInvocations = Objects.requireNonNull(nativeInvocations, "nativeInvocations");
        this.dispatch = Objects.requireNonNull(dispatch, "dispatch");
        this.editorUi = Objects.requireNonNull(editorUi, "editorUi");
        this.ingress = nativeInvocations.ingress(dispatch);
        this.transformer = new TextureAtlasAutoLayoutTransformer(
                entry.ownerInternalName(), entry.memberName(), entry.descriptor(), hostClassLoader, CALLBACK_KEY);
        final StaticSelector dialogEntry = resolverForConstructor.verifiedSelector(DIALOG_INIT_ALIAS);
        this.dialogTransformer = new TextureAtlasAutoLayoutDialogTransformer(
                dialogEntry.ownerInternalName(), dialogEntry.descriptor(), hostClassLoader, DIALOG_INGRESS_KEY);
        this.dialogContributor = new TextureAtlasAutoLayoutDialogContributor(
                algorithmRegistry, Objects.requireNonNull(effectiveLocale, "effectiveLocale"));
        this.dialogIngress = dialogContributor.ingress();
        if (VerifiedTextureAtlasSelectorContract.profileFor(resolverForConstructor.cubismVersion())
                .map(profile -> !profile.statisticsAliases().isEmpty())
                .orElse(false)) {
            final StaticSelector statisticsEntry = resolverForConstructor.verifiedSelector(STATISTICS_VIEW_INIT_ALIAS);
            this.statisticsIngress = editorUi.ingress();
            this.statisticsTransformer = new TextureAtlasAutoLayoutDialogTransformer(
                    statisticsEntry.ownerInternalName(),
                    statisticsEntry.descriptor(),
                    hostClassLoader,
                    STATISTICS_INGRESS_KEY);
        } else {
            this.statisticsIngress = editorUi.ingress();
            this.statisticsTransformer = null;
        }
    }

    /**
     * Builds an installer with runtime-default collaborators and no dispatch, so the hook
     * installs but never diverts the host's automatic layout.
     *
     * @param instrumentation the JVM instrumentation used to retransform the host class
     * @param resolver the verified member resolver for the running Cubism version
     * @param hostClassLoader the loader that owns the host classes to transform
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if the host has no reviewed profile or the capability is
     *                                  not authorized, or if the verified automatic-layout
     *                                  selector is not a boolean-returning instance method
     */
    public static VerifiedTextureAtlasAutoLayoutHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        return fromVerifiedResolver(
                instrumentation,
                resolver,
                hostClassLoader,
                new TextureAtlasNativeInvocationCoordinator(),
                () -> false,
                new RuntimeTextureAtlasEditorUi(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    /**
     * Builds an installer from explicit collaborators, resolving the dialog locale from the
     * Cubism host.
     *
     * @param instrumentation the JVM instrumentation used to retransform the host class
     * @param resolver the verified member resolver for the running Cubism version
     * @param hostClassLoader the loader that owns the host classes to transform
     * @param nativeInvocations the coordinator scoping each native packing invocation
     * @param dispatch runtime-owned dispatch invoked inside that scope; returning false lets
     *                 the host's own layout proceed
     * @param editorUi receives the statistics-view ingress and exposes the editor session
     * @param algorithmRegistry supplies the layout algorithms offered in the injected dialog
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if the host version is unsupported, the capability is not
     *                                  authorized, or the verified selector is invalid
     */
    public static VerifiedTextureAtlasAutoLayoutHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final BooleanSupplier dispatch,
            final RuntimeTextureAtlasEditorUi editorUi,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry algorithmRegistry) {
        return fromVerifiedResolver(
                instrumentation,
                resolver,
                hostClassLoader,
                nativeInvocations,
                dispatch,
                editorUi,
                algorithmRegistry,
                dev.turboism.i18n.CubismHostLocale.resolve());
    }

    /**
     * Builds an installer from explicit collaborators and an explicit dialog locale.
     *
     * <p>This is the verification gate for the whole feature: it admits an exact reviewed
     * version whose record carries {@code cubism.texture-atlas.auto-layout-hook}, checks the
     * profile's alias set against the authorization contract, and rejects a selector that is not
     * a boolean-returning instance method. Nothing is instrumented until {@link #install()} is
     * called. The statistics transformer is wired only where the profile carries statistics
     * aliases; elsewhere the editor UI ingress still attaches but no statistics class is
     * transformed.
     *
     * @param instrumentation the JVM instrumentation used to retransform the host class
     * @param resolver the verified member resolver for the running Cubism version; must not be null
     * @param hostClassLoader the loader that owns the host classes to transform
     * @param nativeInvocations the coordinator scoping each native packing invocation
     * @param dispatch runtime-owned dispatch invoked inside that scope; returning false lets
     *                 the host's own layout proceed
     * @param editorUi receives the statistics-view ingress and exposes the editor session
     * @param algorithmRegistry supplies the layout algorithms offered in the injected dialog
     * @param effectiveLocale the locale the injected dialog labels use; must not be null
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if the host version has no reviewed profile, if the
     *                                  capability is not authorized for that adapter slice, or if
     *                                  the verified automatic-layout selector is not a
     *                                  boolean-returning instance method
     * @throws NullPointerException if {@code resolver} or {@code effectiveLocale} is null
     */
    public static VerifiedTextureAtlasAutoLayoutHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final BooleanSupplier dispatch,
            final RuntimeTextureAtlasEditorUi editorUi,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry algorithmRegistry,
            final Locale effectiveLocale) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        final VerifiedTextureAtlasSelectorContract.Profile profile = VerifiedTextureAtlasSelectorContract.profileFor(
                        verified.cubismVersion())
                .orElseThrow(() ->
                        new IllegalArgumentException("Texture-atlas automatic-layout hook version is unsupported."));
        final Set<String> aliases = union(
                union(
                        union(profile.autoLayoutHookAliases(), profile.nativeInvocationAliases()),
                        profile.dialogInjectionAliases()),
                profile.statisticsAliases());
        if (!verified.authorizesFeature(
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID, CAPABILITY_ID, aliases)) {
            throw new IllegalArgumentException("Texture-atlas automatic-layout hook is not authorized.");
        }
        final StaticSelector entry = verified.verifiedSelector(AUTO_LAYOUT_ALIAS);
        if (entry.kind() != StaticSelector.Kind.METHOD
                || !entry.descriptor().endsWith(")Z")
                || (entry.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified texture-atlas automatic-layout selector is invalid.");
        }
        return new VerifiedTextureAtlasAutoLayoutHookInstaller(
                instrumentation,
                entry,
                hostClassLoader,
                verified,
                nativeInvocations,
                dispatch,
                editorUi,
                algorithmRegistry,
                effectiveLocale);
    }

    /**
     * @return the editor UI this installer wires the native statistics-view ingress into; the
     *         same instance whether or not {@link #install()} has run
     */
    public RuntimeTextureAtlasEditorUi editorUi() {
        return editorUi;
    }

    /**
     * Sets the synchronous lifecycle veto the native automatic-layout entry consults first.
     *
     * <p>The predicate publishes {@code TextureAtlasLifecycleEvent.BeforeVeto} on the host thread and
     * answers {@code true} when a subscriber keeps the current atlas layout. Without it the hook
     * installs unchanged and never blocks the host's own packing.</p>
     *
     * @param veto the entry veto, or {@code null} to leave the entry unvetoed
     */
    public void configureNativeLayoutVeto(final java.util.function.Predicate<Object> veto) {
        if (installed.get()) {
            throw new IllegalStateException("Configure the native layout veto before installation.");
        }
        this.lifecycleVeto = veto;
    }

    /**
     * Enables scale locks that persist with a successful model save.
     *
     * @param home the home
     * @param resources the resources
     * @param locale the locale
     * @param projectFiles the project files
     */
    public void configureScaleLocks(
            final java.nio.file.Path home,
            final dev.turboism.sdk.ui.resource.UiResourceService resources,
            final Locale locale,
            final ProjectFileLifecycleCoordinator projectFiles) {
        if (installed.get()) throw new IllegalStateException("Configure scale locks before installation.");
        if (resolver.isCompatibilityBinding()
                || !resolver.authorizesFeature(
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.TextureAtlasSelectorContract.SCALE_LOCK_ALIASES)
                || !resolver.authorizesFeature(
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        CAPABILITY_ID,
                        Set.of(
                                TextureAtlasScaleLockEditor.DATA_MODEL_DOCUMENT,
                                TextureAtlasScaleLockEditor.MARK_DIRTY))) {
            return;
        }
        final StaticSelector paint = resolver.verifiedSelector(TextureAtlasScaleLockEditor.CANVAS_PAINT);
        scaleLocks = new TextureAtlasScaleLocks(home);
        scaleLockLifecycle = Objects.requireNonNull(projectFiles, "projectFiles");
        scaleLockCompletion = scaleLocks::projectFileCompleted;
        final var editor = new TextureAtlasScaleLockEditor(resolver, scaleLocks, resources, locale);
        scaleLockEditor = editor;
        scaleLockTransformer = new TextureAtlasAutoLayoutDialogTransformer(
                paint.ownerInternalName(),
                paint.memberName(),
                paint.descriptor(),
                hostClassLoader,
                SCALE_LOCK_PAINT_KEY,
                true);
        scaleLockPaint = editor::paint;
        final var adapter = new VerifiedTextureAtlasNativeInvocationAdapter(resolver, scaleLocks);
        scaleLockAdapter = adapter;
        scaleLockVeto = receiver -> {
            try {
                if (!adapter.hasLockedItems(receiver)) return false;
            } catch (RuntimeException failure) {
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "texture-atlas", "Cannot verify texture atlas scale locks before native layout.", failure);
            }
            editor.layoutRejected();
            return true;
        };
    }

    /**
     * Installs the transformers and retransforms the already-loaded host classes.
     *
     * <p>Idempotent: a second call while installed returns without doing anything. The core
     * automatic-layout retransformation is all-or-nothing - if it fails the installer closes
     * itself and rethrows. The dialog and statistics contributions are deliberately fail-open:
     * their retransformation failures are reported to {@code System.err} and swallowed so a
     * cosmetic augmentation cannot disable the core hook. Ingress callbacks are published as
     * system properties before transformation, since the injected bytecode reads them from there.
     *
     * @throws IllegalStateException if the JVM does not support class retransformation, in which
     *                               case the installer stays uninstalled
     * @throws Exception if retransforming the automatic-layout class fails; the installer is
     *                   closed first
     * @return whether the target class was rewritten now or is only armed for a later class load
     */
    public Installation install() throws Exception {
        if (!installed.compareAndSet(false, true)) return currentInstallation();
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            throw new IllegalStateException("Class retransformation is unavailable.");
        }
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() throws Exception {
                return VerifiedTextureAtlasAutoLayoutHookInstaller.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {
                VerifiedTextureAtlasAutoLayoutHookInstaller.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                VerifiedTextureAtlasAutoLayoutHookInstaller.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                VerifiedTextureAtlasAutoLayoutHookInstaller.this.close();
            }
        });
        return currentInstallation();
    }

    private List<Class<?>> prepareAndRegister() throws Exception {
        installed.set(true);
        nativeInvocations.connect(resolver, scaleLocks);
        HostSlotRegistry.put(CALLBACK_KEY, ingress);
        HostSlotRegistry.put(DIALOG_INGRESS_KEY, dialogIngress);
        HostSlotRegistry.put(STATISTICS_INGRESS_KEY, statisticsIngress);
        if (scaleLockTransformer != null) {
            HostSlotRegistry.put(SCALE_LOCK_PAINT_KEY, scaleLockPaint);
            HostSlotRegistry.put(TextureAtlasAutoLayoutTransformer.SCALE_LOCK_VETO_KEY, scaleLockVeto);
        }
        if (lifecycleVeto != null) {
            HostSlotRegistry.put(TextureAtlasAutoLayoutTransformer.LIFECYCLE_VETO_KEY, lifecycleVeto);
        }
        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
        RuntimeTransformerLifecycle.register(instrumentation, dialogTransformer, true);
        if (statisticsTransformer != null) {
            RuntimeTransformerLifecycle.register(instrumentation, statisticsTransformer, true);
        }
        if (scaleLockTransformer != null) {
            RuntimeTransformerLifecycle.register(instrumentation, scaleLockTransformer, true);
        }
        final LoadedClassIndex loadedIndex = LoadedClassIndex.snapshot(instrumentation);
        final Class<?> scaleLockTarget;
        final Class<?> coreTarget;
        try {
            if (scaleLockTransformer != null) {
                scaleLockLifecycle.registerCompletionListener(scaleLockCompletion);
                final String owner = resolver.verifiedSelector(TextureAtlasScaleLockEditor.CANVAS_PAINT)
                        .ownerInternalName()
                        .replace('/', '.');
                scaleLockTarget = findLoadedModifiable(loadedIndex, owner);
            } else {
                scaleLockTarget = null;
            }
            coreTarget = findLoadedModifiable(loadedIndex, targetClassName);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
            throw failure;
        }
        final Class<?> dialogTarget = findLoadedModifiable(loadedIndex, dialogOwnerName);
        Class<?> statisticsTarget = null;
        if (statisticsTransformer != null) {
            try {
                statisticsTarget = findLoadedModifiable(loadedIndex, statisticsTransformerOwnerName());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "texture-atlas",
                        "Texture-atlas statistics contribution retransformation failed safely",
                        failure);
            }
        }
        stagedScaleLockTarget = scaleLockTarget;
        stagedCoreTarget = coreTarget;
        stagedDialogTarget = dialogTarget;
        stagedStatisticsTarget = statisticsTarget;
        final LinkedHashSet<Class<?>> batch = new LinkedHashSet<>();
        if (scaleLockTarget != null) batch.add(scaleLockTarget);
        if (coreTarget != null) batch.add(coreTarget);
        if (dialogTarget != null) batch.add(dialogTarget);
        if (statisticsTarget != null) batch.add(statisticsTarget);
        return batch.isEmpty() ? List.of() : List.copyOf(batch);
    }

    private void finishAfterRetransform() {
        transformedScaleLockClass = stagedScaleLockTarget;
        transformedClass = stagedCoreTarget;
        transformedDialogClass = stagedDialogTarget;
        transformedStatisticsClass = stagedStatisticsTarget;
        stagedScaleLockTarget = null;
        stagedCoreTarget = null;
        stagedDialogTarget = null;
        stagedStatisticsTarget = null;
    }

    private void weaveInline() throws Exception {
        final List<Class<?>> batch = prepareAndRegister();
        final Class<?> scaleLockTarget = stagedScaleLockTarget;
        final Class<?> coreTarget = stagedCoreTarget;
        final Class<?> dialogTarget = stagedDialogTarget;
        final Class<?> statisticsTarget = stagedStatisticsTarget;
        if (!batch.isEmpty()) {
            try {
                instrumentation.retransformClasses(batch.toArray(Class<?>[]::new));
                finishAfterRetransform();
            } catch (Throwable batchFailure) {
                FatalErrors.rethrowIfFatal(batchFailure);
                stagedScaleLockTarget = null;
                stagedCoreTarget = null;
                stagedDialogTarget = null;
                stagedStatisticsTarget = null;
                retransformIndividually(scaleLockTarget, coreTarget, dialogTarget, statisticsTarget);
            }
        } else {
            finishAfterRetransform();
        }
    }

    private Class<?> findLoadedModifiable(final LoadedClassIndex loadedIndex, final String binaryName) {
        for (final Class<?> loaded : loadedIndex.named(binaryName)) {
            if (loaded.getClassLoader() == hostClassLoader && instrumentation.isModifiableClass(loaded)) {
                return loaded;
            }
        }
        return null;
    }

    private void retransformIndividually(
            final Class<?> scaleLockTarget,
            final Class<?> coreTarget,
            final Class<?> dialogTarget,
            final Class<?> statisticsTarget)
            throws Exception {
        try {
            if (scaleLockTarget != null) {
                instrumentation.retransformClasses(scaleLockTarget);
                transformedScaleLockClass = scaleLockTarget;
            }
            if (coreTarget != null) {
                instrumentation.retransformClasses(coreTarget);
                transformedClass = coreTarget;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
            throw failure;
        }
        // Dialog contribution is a best-effort augmentation: a retransformation failure
        // must not tear down the core automatic-layout hook (fail-open isolation).
        if (dialogTarget != null) {
            try {
                instrumentation.retransformClasses(dialogTarget);
                transformedDialogClass = dialogTarget;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "texture-atlas", "Texture-atlas dialog contribution retransformation failed safely", failure);
            }
        }
        if (statisticsTarget != null) {
            try {
                instrumentation.retransformClasses(statisticsTarget);
                transformedStatisticsClass = statisticsTarget;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "texture-atlas",
                        "Texture-atlas statistics contribution retransformation failed safely",
                        failure);
            }
        }
    }

    /**
     * Reports what this installation actually rewrote.
     *
     * <p>{@link Installation#RETRANSFORMED} requires an already loaded automatic-layout class that
     * this call retransformed. A registered transformer alone proves nothing about the host bytes,
     * so an unloaded target reports {@link Installation#ARMED_NOT_LOADED} instead.</p>
     *
     * @return the installation outcome for the current call
     */
    public Installation currentInstallation() {
        return transformedClass == null ? Installation.ARMED_NOT_LOADED : Installation.RETRANSFORMED;
    }

    private String statisticsTransformerOwnerName() {
        if (statisticsTransformer == null) return "";
        return resolver.verifiedSelector(STATISTICS_VIEW_INIT_ALIAS)
                .ownerInternalName()
                .replace('/', '.');
    }

    @Override
    public void close() {
        if (!installed.compareAndSet(true, false)) return;
        instrumentation.removeTransformer(transformer);
        instrumentation.removeTransformer(dialogTransformer);
        if (statisticsTransformer != null) {
            instrumentation.removeTransformer(statisticsTransformer);
        }
        if (scaleLockTransformer != null) {
            scaleLockLifecycle.unregisterCompletionListener(scaleLockCompletion);
            instrumentation.removeTransformer(scaleLockTransformer);
            HostSlotRegistry.remove(SCALE_LOCK_PAINT_KEY, scaleLockPaint);
            HostSlotRegistry.remove(TextureAtlasAutoLayoutTransformer.SCALE_LOCK_VETO_KEY, scaleLockVeto);
            scaleLockEditor.close();
            if (scaleLockAdapter != null) {
                scaleLockAdapter.close();
                scaleLockAdapter = null;
            }
        }
        HostSlotRegistry.remove(CALLBACK_KEY, ingress);
        HostSlotRegistry.remove(DIALOG_INGRESS_KEY, dialogIngress);
        HostSlotRegistry.remove(STATISTICS_INGRESS_KEY, statisticsIngress);
        if (lifecycleVeto != null) {
            HostSlotRegistry.remove(TextureAtlasAutoLayoutTransformer.LIFECYCLE_VETO_KEY, lifecycleVeto);
        }
        nativeInvocations.deactivate();
        final Class<?> scaleLockLoaded = transformedScaleLockClass;
        transformedScaleLockClass = null;
        final Class<?> loaded = transformedClass;
        transformedClass = null;
        final Class<?> dialogLoaded = transformedDialogClass;
        transformedDialogClass = null;
        final Class<?> statisticsLoaded = statisticsTransformer != null ? transformedStatisticsClass : null;
        transformedStatisticsClass = null;
        final LinkedHashSet<Class<?>> batch = new LinkedHashSet<>();
        addIfModifiable(batch, scaleLockLoaded);
        addIfModifiable(batch, loaded);
        addIfModifiable(batch, dialogLoaded);
        addIfModifiable(batch, statisticsLoaded);
        if (batch.isEmpty()) {
            return;
        }
        if (BatchRetransform.isRestoreBatchActive()) {
            BatchRetransform.restoreOrDefer(
                    instrumentation,
                    batch,
                    null,
                    failure -> new IllegalStateException(
                            "Texture-atlas automatic-layout hook restoration failed.", failure));
            return;
        }
        try {
            instrumentation.retransformClasses(batch.toArray(Class<?>[]::new));
        } catch (Throwable batchFailure) {
            FatalErrors.rethrowIfFatal(batchFailure);
            restoreIndividually(scaleLockLoaded, loaded, dialogLoaded, statisticsLoaded);
        }
    }

    private void addIfModifiable(final LinkedHashSet<Class<?>> batch, final Class<?> type) {
        if (type != null && instrumentation.isModifiableClass(type)) {
            batch.add(type);
        }
    }

    private void restoreIndividually(
            final Class<?> scaleLockLoaded,
            final Class<?> loaded,
            final Class<?> dialogLoaded,
            final Class<?> statisticsLoaded) {
        final LinkedHashSet<Class<?>> attempted = new LinkedHashSet<>();
        IllegalStateException failure = null;
        failure =
                restoreSingle(attempted, scaleLockLoaded, "Texture-atlas scale lock hook restoration failed.", failure);
        failure = restoreSingle(attempted, loaded, "Texture-atlas automatic-layout hook restoration failed.", failure);
        failure = restoreSingle(
                attempted, dialogLoaded, "Texture-atlas automatic-layout dialog restoration failed.", failure);
        failure = restoreSingle(
                attempted, statisticsLoaded, "Texture-atlas statistics contribution restoration failed.", failure);
        if (failure != null) {
            throw failure;
        }
    }

    private IllegalStateException restoreSingle(
            final LinkedHashSet<Class<?>> attempted,
            final Class<?> type,
            final String message,
            final IllegalStateException priorFailure) {
        if (type == null || !attempted.add(type) || !instrumentation.isModifiableClass(type)) {
            return priorFailure;
        }
        try {
            instrumentation.retransformClasses(type);
            return priorFailure;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            final IllegalStateException wrapped = new IllegalStateException(message, failure);
            if (priorFailure == null) {
                return wrapped;
            }
            priorFailure.addSuppressed(wrapped);
            return priorFailure;
        }
    }

    private static Set<String> union(final Set<String> left, final Set<String> right) {
        final java.util.HashSet<String> values = new java.util.HashSet<>(left);
        values.addAll(right);
        return Set.copyOf(values);
    }
}
