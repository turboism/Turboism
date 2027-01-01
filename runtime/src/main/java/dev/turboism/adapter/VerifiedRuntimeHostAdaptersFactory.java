package dev.turboism.adapter;

import dev.turboism.mapping.verification.RecentPreviewVerificationManifest;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.StatusBarVerificationManifest;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.resolver.SliceResolverFactory;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Production composition helper for pinned, reviewed host-adapter verification evidence.
 *
 * <p>The production entrypoint is {@link #create(HostVerificationEvidence)}. Its typed evidence
 * validates that every present slice attests the same artifact and defining classloader before
 * the independently pinned resolver factories are invoked.</p>
 */
public final class VerifiedRuntimeHostAdaptersFactory {

    private final SliceResolverFactory projectResolverFactory;
    private final SliceResolverFactory clipMaskResolverFactory;
    private final SliceResolverFactory statusBarResolverFactory;
    private final SliceResolverFactory embeddedPanelResolverFactory;
    private final java.util.function.Supplier<java.util.Locale> locale;
    private final Consumer<String> diagnostics;

    /** Creates a new {@code VerifiedRuntimeHostAdaptersFactory} instance. */
    public VerifiedRuntimeHostAdaptersFactory() {
        this(
                SliceRegistry.PROJECT_WORKSPACE.resolverFactory(),
                SliceRegistry.CLIP_MASK.resolverFactory(),
                SliceRegistry.STATUS_BAR.resolverFactory(),
                () -> java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY),
                ignored -> {});
    }

    /**
     * Production factory: receives the one startup-resolved effective locale.
     *
     * @param effectiveLocale the effective locale
     */
    public VerifiedRuntimeHostAdaptersFactory(final java.util.Locale effectiveLocale) {
        this(effectiveLocale, ignored -> {});
    }

    /**
     * Production factory with a sanitized recent-preview diagnostics sink.
     *
     * @param effectiveLocale the effective locale
     * @param diagnostics the diagnostics
     */
    public VerifiedRuntimeHostAdaptersFactory(
            final java.util.Locale effectiveLocale, final Consumer<String> diagnostics) {
        this(fixedLocale(effectiveLocale), diagnostics);
    }

    /**
     * Production factory: receives the runtime's shared effective-locale source, so
     * locale settled after this factory's composition is honored at render time.
     *
     * @param effectiveLocale the effective locale
     */
    public VerifiedRuntimeHostAdaptersFactory(final java.util.function.Supplier<java.util.Locale> effectiveLocale) {
        this(effectiveLocale, ignored -> {});
    }

    /**
     * Production factory with an effective-locale source and a sanitized diagnostics sink.
     *
     * @param effectiveLocale the effective locale
     * @param diagnostics the diagnostics
     */
    public VerifiedRuntimeHostAdaptersFactory(
            final java.util.function.Supplier<java.util.Locale> effectiveLocale, final Consumer<String> diagnostics) {
        this(
                SliceRegistry.PROJECT_WORKSPACE.resolverFactory(),
                SliceRegistry.CLIP_MASK.resolverFactory(),
                SliceRegistry.STATUS_BAR.resolverFactory(),
                effectiveLocale,
                diagnostics);
    }

    VerifiedRuntimeHostAdaptersFactory(
            final SliceResolverFactory projectResolverFactory, final SliceResolverFactory clipMaskResolverFactory) {
        this(
                projectResolverFactory,
                clipMaskResolverFactory,
                SliceRegistry.STATUS_BAR.resolverFactory(),
                () -> java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY),
                ignored -> {});
    }

    VerifiedRuntimeHostAdaptersFactory(
            final SliceResolverFactory projectResolverFactory,
            final SliceResolverFactory clipMaskResolverFactory,
            final SliceResolverFactory statusBarResolverFactory) {
        this(
                projectResolverFactory,
                clipMaskResolverFactory,
                statusBarResolverFactory,
                java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY));
    }

    VerifiedRuntimeHostAdaptersFactory(
            final SliceResolverFactory projectResolverFactory,
            final SliceResolverFactory clipMaskResolverFactory,
            final SliceResolverFactory statusBarResolverFactory,
            final java.util.Locale locale) {
        this(
                projectResolverFactory,
                clipMaskResolverFactory,
                statusBarResolverFactory,
                fixedLocale(locale),
                ignored -> {});
    }

    VerifiedRuntimeHostAdaptersFactory(
            final SliceResolverFactory projectResolverFactory,
            final SliceResolverFactory clipMaskResolverFactory,
            final SliceResolverFactory statusBarResolverFactory,
            final java.util.Locale locale,
            final Consumer<String> diagnostics) {
        this(
                projectResolverFactory,
                clipMaskResolverFactory,
                statusBarResolverFactory,
                fixedLocale(locale),
                diagnostics);
    }

    VerifiedRuntimeHostAdaptersFactory(
            final SliceResolverFactory projectResolverFactory,
            final SliceResolverFactory clipMaskResolverFactory,
            final SliceResolverFactory statusBarResolverFactory,
            final java.util.function.Supplier<java.util.Locale> locale,
            final Consumer<String> diagnostics) {
        this(
                projectResolverFactory,
                clipMaskResolverFactory,
                statusBarResolverFactory,
                SliceRegistry.EMBEDDED_PANEL.resolverFactory(),
                locale,
                diagnostics);
    }

    VerifiedRuntimeHostAdaptersFactory(
            final SliceResolverFactory projectResolverFactory,
            final SliceResolverFactory clipMaskResolverFactory,
            final SliceResolverFactory statusBarResolverFactory,
            final SliceResolverFactory embeddedPanelResolverFactory,
            final java.util.function.Supplier<java.util.Locale> locale,
            final Consumer<String> diagnostics) {
        this.projectResolverFactory = Objects.requireNonNull(projectResolverFactory, "projectResolverFactory");
        this.clipMaskResolverFactory = Objects.requireNonNull(clipMaskResolverFactory, "clipMaskResolverFactory");
        this.statusBarResolverFactory = Objects.requireNonNull(statusBarResolverFactory, "statusBarResolverFactory");
        this.embeddedPanelResolverFactory =
                Objects.requireNonNull(embeddedPanelResolverFactory, "embeddedPanelResolverFactory");
        this.locale = Objects.requireNonNull(locale, "locale");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    private static java.util.function.Supplier<java.util.Locale> fixedLocale(final java.util.Locale locale) {
        final java.util.Locale required = Objects.requireNonNull(locale, "locale");
        return () -> required;
    }

    /**
     * Builds the host adapter bundle from verification evidence, connecting only the slices that
     * actually carry evidence and leaving every other adapter in safe mode. The project/workspace slice
     * is always required; clip-mask, auto-backup, status-bar, and embedded-panel slices are optional and
     * layered on when present. The recent-preview surface additionally requires the project and panel
     * resolvers to satisfy the recent-preview verification manifest, and fails closed to the base bundle
     * when they do not.
     *
     * @param evidence reviewed records, verified artifacts, and host class loaders per slice
     * @return the composed adapter bundle
     * @throws NullPointerException when {@code evidence} is null
     * @throws IOException when a reviewed record or verified artifact cannot be read
     */
    public RuntimeHostAdapters create(final HostVerificationEvidence evidence) throws IOException {
        return create(evidence, null);
    }

    /**
     * Builds the host adapter bundle from verification evidence, optionally reusing an already
     * verified embedded-panel resolver so startup wiring does not verify the embedded-panel slice
     * twice.
     *
     * @param evidence reviewed records, verified artifacts, and host class loaders per slice
     * @param embeddedPanelResolver prebuilt embedded-panel resolver to reuse, or {@code null} to
     *     build one on demand when embedded-panel evidence is present
     * @return the composed adapter bundle
     * @throws NullPointerException when {@code evidence} is null
     * @throws IOException when a reviewed record or verified artifact cannot be read
     */
    public RuntimeHostAdapters create(
            final HostVerificationEvidence evidence, final VerifiedMemberResolver embeddedPanelResolver)
            throws IOException {
        Objects.requireNonNull(evidence, "evidence");
        final HostVerificationEvidence.Slice project = evidence.projectWorkspace();
        final VerifiedMemberResolver projectResolver = createResolver(projectResolverFactory, project);
        final RuntimeHostAdapters base;
        if (evidence.clipMask().isEmpty()) {
            base = RuntimeHostAdapters.withVerifiedProjectWorkspace(projectResolver);
        } else {
            final HostVerificationEvidence.Slice clipMask = evidence.clipMask().orElseThrow();
            final VerifiedMemberResolver clipMaskResolver = createResolver(clipMaskResolverFactory, clipMask);
            base = RuntimeHostAdapters.withVerifiedProjectWorkspaceAndClipMask(projectResolver, clipMaskResolver);
        }
        RuntimeHostAdapters composed = base;
        if (evidence.autoBackup().isPresent()) {
            final HostVerificationEvidence.Slice autoBackup =
                    evidence.autoBackup().orElseThrow();
            final VerifiedMemberResolver autoBackupResolver =
                    createResolver(SliceRegistry.AUTO_BACKUP.resolverFactory(), autoBackup);
            composed = RuntimeHostAdapters.withVerifiedAutoBackup(composed, autoBackupResolver);
        }
        if (evidence.statusBar()
                .filter(VerifiedRuntimeHostAdaptersFactory::hasCompleteStatusBarContract)
                .isPresent()) {
            final HostVerificationEvidence.Slice statusBar =
                    evidence.statusBar().orElseThrow();
            final VerifiedMemberResolver statusBarResolver = createResolver(statusBarResolverFactory, statusBar);
            composed = RuntimeHostAdapters.withVerifiedStatusBar(composed, statusBarResolver);
        }
        if (evidence.embeddedPanel().isPresent()) {
            final HostVerificationEvidence.Slice panel =
                    evidence.embeddedPanel().orElseThrow();
            final VerifiedMemberResolver panelResolver = embeddedPanelResolver != null
                    ? embeddedPanelResolver
                    : createResolver(embeddedPanelResolverFactory, panel);
            if (RecentPreviewVerificationManifest.authorizes(projectResolver, panelResolver)) {
                composed = RuntimeHostAdapters.withVerifiedRecentPreview(
                        composed, projectResolver, panelResolver, locale, diagnostics);
            } else {
                diagnose("adapter-diag:resolver-pair-unauthorized");
            }
            // unauthorized recent-preview slices fail closed: the base bundle is kept.
        } else {
            diagnose("adapter-diag:embedded-panel-evidence-missing");
        }
        return composed;
    }

    static boolean hasCompleteStatusBarContract(final HostVerificationEvidence.Slice slice) {
        return slice.contract()
                .filter(SliceContract::compatible)
                .map(contract -> contract.capabilities().containsAll(StatusBarVerificationManifest.CAPABILITY_IDS))
                .orElse(true);
    }

    private static VerifiedMemberResolver createResolver(
            final SliceResolverFactory factory, final HostVerificationEvidence.Slice slice) throws IOException {
        final SliceContract contract =
                slice.contract().filter(SliceContract::compatible).orElse(null);
        return contract == null
                ? factory.create(slice.reviewedRecord(), slice.verifiedArtifact(), slice.hostClassLoader())
                : factory.createCompatible(
                        slice.reviewedRecord(), slice.verifiedArtifact(), slice.hostClassLoader(), contract);
    }

    private void diagnose(final String message) {
        try {
            diagnostics.accept(message);
        } catch (RuntimeException ignored) {
            // Diagnostics must not change verified host admission behavior.
        }
    }

    /**
     * Builds a bundle with only the project/workspace slice connected; every other adapter stays in
     * safe mode until it receives its own evidence.
     *
     * @param reviewedRecord path to the reviewed member record for this slice
     * @param hostArtifact path to the host artifact whose digest was verified
     * @param hostClassLoader loader through which the verified host members are resolved
     * @return a bundle with the verified project/workspace adapter installed
     * @throws IOException when the reviewed record or host artifact cannot be read
     */
    public RuntimeHostAdapters projectWorkspace(
            final Path reviewedRecord, final Path hostArtifact, final ClassLoader hostClassLoader) throws IOException {
        final VerifiedMemberResolver resolver =
                projectResolverFactory.create(reviewedRecord, hostArtifact, hostClassLoader);
        return RuntimeHostAdapters.withVerifiedProjectWorkspace(resolver);
    }
}
