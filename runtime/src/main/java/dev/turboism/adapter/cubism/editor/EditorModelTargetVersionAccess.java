package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorModelTargetVersionReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelTargetVersionWriteSelectorContract;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Verified access to Cubism Editor's active model target SDK version and toolbar sync. */
final class EditorModelTargetVersionAccess implements AutoCloseable {

    private static final String READ_OPERATION_LABEL = "Cubism model target-version read";
    private static final String WRITE_OPERATION_LABEL = "Cubism model target-version write";
    private static final String READ_CAPABILITY_LABEL = "Model target-version access";
    private static final String WRITE_CAPABILITY_LABEL = "Model target-version switching";
    private static final int IMMEDIATE_INSPECTOR_REFRESH_DELAY_MS = 0;

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_APP_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String ALIAS_APP_CURRENT_VIEW = "cubism.editor-model.app-controller.current-view";
    private static final String ALIAS_APP_COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String ALIAS_APP_MAIN_FRAME = "cubism.editor-model.app-controller.main-frame";
    private static final String ALIAS_APP_ART_PATH_ENABLE_CHECK =
            "cubism.editor-model.app-controller.art-path-enable-check";
    private static final String ALIAS_COMPLETE_PACK_UPDATE_INSPECTOR =
            "cubism.editor-model.complete-pack.update-inspector";
    private static final String ALIAS_MAIN_FRAME_VIEW_CONTEXT_CHANGED =
            "cubism.editor-model.main-frame.view-context-changed";
    private static final String ALIAS_MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String ALIAS_MODELING_DOCUMENT_MARK_DIRTY = "cubism.editor-model.modeling-document.mark-dirty";
    private static final String ALIAS_MODEL_SOURCE_TARGET_VERSION = "cubism.editor-model.model-source.target-version";
    private static final String ALIAS_MODEL_SOURCE_SET_TARGET_VERSION =
            "cubism.editor-model.model-source.set-target-version";
    private static final String ALIAS_MODEL_SOURCE_UPDATE_INSTANCES =
            "cubism.editor-model.model-source.update-instances";
    private static final String ALIAS_TARGET_VERSION_NUMBER = "cubism.editor-model.target-version.number";
    private static final String ALIAS_TARGET_VERSION_VALUES = "cubism.editor-model.target-version.values";

    private final VerifiedMemberResolver resolver;
    private final EditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;

    EditorModelTargetVersionAccess(final VerifiedMemberResolver resolver, final EditorModelGuard modelGuard) {
        this(resolver, modelGuard, null);
    }

    EditorModelTargetVersionAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorCoreCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorCoreCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
    }

    /** Reads the active model's configured target version on the Editor host thread. */
    Optional<ModelTargetVersion> targetVersion(
            final String expectedIdentity, final Object source, final Object expectedModel) {
        requireAuthorization(
                EditorModelTargetVersionReadSelectorContract.CAPABILITY_ID,
                EditorModelTargetVersionReadSelectorContract.REQUIRED_ALIASES,
                READ_CAPABILITY_LABEL);
        return EditorHostThread.dispatch(READ_OPERATION_LABEL, () -> {
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            return readTargetVersion(source);
        });
    }

    /** Lists selectable target versions supported by the running Cubism Editor host. */
    List<ModelTargetVersion> supportedTargetVersions(final String expectedIdentity, final Object expectedModel) {
        requireAuthorization(
                EditorModelTargetVersionReadSelectorContract.CAPABILITY_ID,
                EditorModelTargetVersionReadSelectorContract.REQUIRED_ALIASES,
                READ_CAPABILITY_LABEL);
        return EditorHostThread.dispatch(READ_OPERATION_LABEL, () -> {
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            final LinkedHashSet<ModelTargetVersion> supported = new LinkedHashSet<>();
            for (Object entry : hostTargetVersionValues()) {
                final int versionNumber = versionNumberOf(entry);
                ModelTargetVersion.fromVersionNumber(versionNumber).ifPresent(supported::add);
            }
            return List.copyOf(new ArrayList<>(supported));
        });
    }

    /**
     * Switches the active model's target version on the Editor host thread and refreshes the
     * toolbar dropdown, ArtPath state, and Inspector without opening a modal dialog.
     */
    void setTargetVersion(
            final String expectedIdentity,
            final Object source,
            final Object expectedModel,
            final ModelTargetVersion version) {
        Objects.requireNonNull(version, "version");
        requireAuthorization(
                EditorModelTargetVersionWriteSelectorContract.CAPABILITY_ID,
                EditorModelTargetVersionWriteSelectorContract.REQUIRED_ALIASES,
                WRITE_CAPABILITY_LABEL);
        EditorHostThread.dispatch(WRITE_OPERATION_LABEL, () -> {
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            final Object hostTarget = resolveHostTargetVersion(version);
            if (readTargetVersion(source).filter(version::equals).isPresent()) {
                return null;
            }
            callSites.modelSourceSetTargetVersion().invoke(source, hostTarget);
            callSites.modelSourceUpdateInstances().invoke(source);
            refreshEditorUi(callSites.appControllerInstance().invokeStatic());
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            final Optional<ModelTargetVersion> actual = readTargetVersion(source);
            if (actual.isEmpty() || !version.equals(actual.get())) {
                throw new IllegalStateException("Cubism model target-version write did not persist: expected "
                        + version
                        + ", actual "
                        + actual.map(Enum::name).orElse("UNSELECTED"));
            }
            return null;
        });
    }

    private Optional<ModelTargetVersion> readTargetVersion(final Object source) {
        final Object raw = callSites.modelSourceTargetVersion().invoke(source);
        if (raw == null) {
            return Optional.empty();
        }
        return ModelTargetVersion.fromVersionNumber(versionNumberOf(raw));
    }

    private Object resolveHostTargetVersion(final ModelTargetVersion requested) {
        for (Object entry : hostTargetVersionValues()) {
            if (versionNumberOf(entry) == requested.versionNumber()) {
                return entry;
            }
        }
        throw new IllegalArgumentException("Cubism Editor does not support target version: " + requested);
    }

    private Object[] hostTargetVersionValues() {
        final Object raw = callSites.targetVersionValues().invokeStatic();
        if (!(raw instanceof Object[] values)) {
            throw new IllegalStateException("Cubism target-version catalog is unavailable.");
        }
        return values;
    }

    private int versionNumberOf(final Object hostVersion) {
        if (hostVersion == null) {
            throw new IllegalStateException("Cubism target-version entry is null.");
        }
        final Object value = callSites.targetVersionNumber().invoke(hostVersion);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Cubism target-version number is unavailable.");
        }
        return number.intValue();
    }

    private void refreshEditorUi(final Object app) {
        final Object document = callSites.appControllerCurrentDocument().invoke(app);
        if (callSites.modelingDocumentClass().isInstance(document)) {
            callSites.modelingDocumentMarkDirty().invoke(document);
        }
        callSites.appControllerArtPathEnableCheck().invoke(app);
        final Object completePack = callSites.appControllerCompletePack().invoke(app);
        if (completePack != null) {
            callSites
                    .completePackUpdateInspector()
                    .invoke(completePack, Integer.valueOf(IMMEDIATE_INSPECTOR_REFRESH_DELAY_MS));
        }
        // Calling viewContextChanged after mutating modelSource updates the main toolbar dropdown
        // to the active model's target version without triggering Cubism's confirmation dialog.
        final Object currentView = callSites.appControllerCurrentView().invoke(app);
        final Object mainFrame = callSites.appControllerMainFrame().invoke(app);
        if (currentView != null && mainFrame != null) {
            callSites.mainFrameViewContextChanged().invoke(mainFrame, currentView);
        }
    }

    private void requireAuthorization(final String capabilityId, final Set<String> aliases, final String label) {
        if (!resolver.authorizesFeature(
                EditorModelTargetVersionReadSelectorContract.ADAPTER_SLICE_ID, capabilityId, aliases)) {
            throw new UnsupportedOperationException(label + " is unavailable without exact verified host evidence.");
        }
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
