package dev.turboism.adapter.cubism.modeling;

import static dev.turboism.mapping.selector.ModelingSelectionSelectorContract.*;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.SelectorAdmission;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;
import java.util.Optional;
import javax.swing.JComponent;

/** Resolves exact document/mode/model/view/component/camera identity without opening an edit session. */
public final class NativeModelingToolSessionResolver {

    static final EditorCallSiteScope<GeneratedModelingToolCallSites> CALL_SITES = new EditorCallSiteScope<>(
            GeneratedModelingToolCallSites::bind,
            GeneratedModelingToolCallSites::isClosed,
            GeneratedModelingToolCallSites::close);
    private final VerifiedMemberResolver resolver;

    /**
     * Creates a new {@code NativeModelingToolSessionResolver} instance.
     *
     * @param resolver the resolver
     */
    public NativeModelingToolSessionResolver(VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        if (!SelectorAdmission.authorizesModelingSelection(resolver)) {
            throw new IllegalArgumentException("ordinary modeling brush selectors are not authorized");
        }
    }

    /**
     * Resolves ordinary modeling mode without borrowing an edit already in progress.
     *
     * @return the resolve
     */
    public Optional<Identity> resolve() {
        return resolve(false);
    }

    private Optional<Identity> resolve(boolean allowEditing) {
        if (!SelectorAdmission.authorizesModelingSelection(resolver)) return Optional.empty();
        final Object app = NativeModelingToolSessionResolver.CALL_SITES.callStatic(
                resolver, GeneratedModelingToolCallSites::appControllerInstance);
        final Object document = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::appControllerCurrentDocument, app);
        if (!NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                resolver, GeneratedModelingToolCallSites::modelingDocumentClass, document)) return Optional.empty();
        final Object mode = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingDocumentCurrentEditMode, document);
        if (!NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                        resolver, GeneratedModelingToolCallSites::modelingModeClass, mode)
                || (!allowEditing
                        && Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                                resolver, GeneratedModelingToolCallSites::modelingModeIsEditing, mode))))
            return Optional.empty();
        final Object view = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingDocumentLastActiveView, document);
        if (!NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                        resolver, GeneratedModelingToolCallSites::modelingViewClass, view)
                || NativeModelingToolSessionResolver.CALL_SITES.call(
                                resolver, GeneratedModelingToolCallSites::appControllerCurrentView, app)
                        != view) return Optional.empty();
        final Object pack = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::viewCompletePack, view);
        final Object mainView = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::completePackMainView, pack);
        final Object rawComponent = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::widgetJcomponent, mainView);
        final Object camera = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingViewCamera, view);
        final Object model = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingViewModel, view);
        final Object selector = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingModeSelector, mode);
        if (!(rawComponent instanceof JComponent component) || camera == null || model == null || selector == null) {
            return Optional.empty();
        }
        return Optional.of(new Identity(app, document, mode, model, view, pack, component, camera, selector));
    }

    /**
     * Compares every target identity, allowing this adapter's own brief selection transaction.
     *
     * @param expected the expected
     * @return {@code true} if is current
     */
    public boolean isCurrent(Identity expected) {
        return expected != null && resolve(true).filter(expected::same).isPresent();
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    /**
     * Immutable native target identities used only inside verified runtime adapters.
     *
     * @param app the app
     * @param document the document
     * @param mode the mode
     * @param model the model
     * @param view the view
     * @param pack the pack
     * @param component the component
     * @param camera the camera
     * @param selector the selector
     */
    public record Identity(
            Object app,
            Object document,
            Object mode,
            Object model,
            Object view,
            Object pack,
            JComponent component,
            Object camera,
            Object selector) {
        /**
         * Uses reference identity for every native owner, view, camera and component.
         *
         * @param other the other
         * @return {@code true} if same succeeds
         */
        public boolean same(Identity other) {
            return other != null
                    && app == other.app
                    && document == other.document
                    && mode == other.mode
                    && model == other.model
                    && view == other.view
                    && pack == other.pack
                    && component == other.component
                    && camera == other.camera
                    && selector == other.selector;
        }
    }
}
