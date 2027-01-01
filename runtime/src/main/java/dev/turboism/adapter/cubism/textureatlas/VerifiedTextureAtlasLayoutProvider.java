package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Exact texture-atlas authoring provider bound to the reviewed selector {@link
 * VerifiedTextureAtlasSelectorContract.Profile Profile} supplied by the caller, so the host
 * version is data rather than part of the type name.
 */
public final class VerifiedTextureAtlasLayoutProvider implements TextureAtlasLayoutProvider {

    private final VerifiedTextureAtlasLayoutProviderEngine engine;
    private final TextureAtlasDataModelCapture capture;

    /**
     * Creates a provider that uses the standalone native {@code edit-mode} path.
     *
     * @param ambientScopeActive reports whether an authoring transaction ambient scope is open
     *        on the calling thread; while it reports active without an {@link EditorAuthoringWriter},
     *        {@link #apply} refuses with {@link ApplyOutcome#REJECTED} before any native edit,
     *        staging or image work
     * @param resolver the resolver
     * @param sessionIdentity the session identity
     * @param capture the capture
     * @param profile the profile
     */
    public VerifiedTextureAtlasLayoutProvider(
            final VerifiedMemberResolver resolver,
            final String sessionIdentity,
            final TextureAtlasDataModelCapture capture,
            final VerifiedTextureAtlasSelectorContract.Profile profile,
            final BooleanSupplier ambientScopeActive) {
        this(resolver, sessionIdentity, capture, profile, ambientScopeActive, null);
    }

    /**
     * Creates a provider that composes writes through {@code authoringWriter} when supplied,
     * falling back to the standalone native {@code edit-mode} path when {@code authoringWriter}
     * is {@code null}.
     *
     * @param resolver the resolver
     * @param sessionIdentity the session identity
     * @param capture the capture
     * @param profile the profile
     * @param ambientScopeActive the ambient scope active
     * @param authoringWriter the authoring writer
     */
    public VerifiedTextureAtlasLayoutProvider(
            final VerifiedMemberResolver resolver,
            final String sessionIdentity,
            final TextureAtlasDataModelCapture capture,
            final VerifiedTextureAtlasSelectorContract.Profile profile,
            final BooleanSupplier ambientScopeActive,
            final EditorAuthoringWriter authoringWriter) {
        Objects.requireNonNull(profile, "profile");
        this.capture = java.util.Objects.requireNonNull(capture, "capture");
        engine = new VerifiedTextureAtlasLayoutProviderEngine(
                resolver,
                sessionIdentity,
                capture,
                profile.cubismVersion(),
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                VerifiedTextureAtlasSelectorContract.CAPABILITY_ID,
                profile.requiredAliases(),
                ambientScopeActive,
                authoringWriter);
    }

    @Override
    public Optional<TextureAtlasAuthoringState> current() {
        return engine.current();
    }

    Optional<VerifiedTextureAtlasLayoutProviderEngine.PreparedApply> prepareApply() {
        return engine.prepareApply();
    }

    ApplyOutcome applyPrepared(
            final VerifiedTextureAtlasLayoutProviderEngine.PreparedApply prepared, final TextureAtlasLayoutPlan plan) {
        return engine.applyPrepared(Objects.requireNonNull(prepared, "prepared"), Objects.requireNonNull(plan, "plan"));
    }

    @Override
    public ApplyOutcome apply(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
        return engine.apply(Objects.requireNonNull(expected, "expected"), Objects.requireNonNull(plan, "plan"));
    }

    @Override
    public ApplyOutcome applyVerified(
            final TextureAtlasAuthoringState expected,
            final TextureAtlasAuthoringState verifiedCurrent,
            final TextureAtlasLayoutPlan plan) {
        return engine.applyVerified(
                Objects.requireNonNull(expected, "expected"),
                Objects.requireNonNull(verifiedCurrent, "verifiedCurrent"),
                Objects.requireNonNull(plan, "plan"));
    }

    @Override
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        capture.attachEventBroker(broker);
    }

    @Override
    public void onDeactivate() {
        engine.deactivate();
    }

    int cachedOutlineCountForTest() {
        return engine.cachedOutlineCountForTest();
    }

    long fullProjectionCount() {
        return engine.fullProjectionCount();
    }

    long outlineExtractionCount() {
        return engine.outlineExtractionCount();
    }

    void setProjectionReuseEnabled(final boolean enabled) {
        engine.setProjectionReuseEnabled(enabled);
    }
}
