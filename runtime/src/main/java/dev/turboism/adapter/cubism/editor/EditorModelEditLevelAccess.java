package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorModelEditLevelReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelEditLevelWriteSelectorContract;
import dev.turboism.sdk.cubism.model.ModelEditLevel;
import java.util.Objects;

/** Verified access to Cubism Editor's active model edit level. */
final class EditorModelEditLevelAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;

    EditorModelEditLevelAccess(final VerifiedMemberResolver resolver, final EditorModelGuard modelGuard) {
        this(resolver, modelGuard, null);
    }

    EditorModelEditLevelAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final GeneratedEditorCoreCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
    }

    ModelEditLevel level(final String expectedIdentity, final Object expectedModel) {
        requireAuthorization(
                EditorModelEditLevelReadSelectorContract.CAPABILITY_ID,
                EditorModelEditLevelReadSelectorContract.REQUIRED_ALIASES,
                "Model edit-level access");
        return EditorHostThread.dispatch("Cubism model edit-level", () -> {
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            return currentLevel(app());
        });
    }

    void setLevel(final String expectedIdentity, final Object expectedModel, final ModelEditLevel level) {
        Objects.requireNonNull(level, "level");
        requireAuthorization(
                EditorModelEditLevelWriteSelectorContract.CAPABILITY_ID,
                EditorModelEditLevelWriteSelectorContract.REQUIRED_ALIASES,
                "Model edit-level switching");
        EditorHostThread.dispatch("Cubism model edit-level", () -> {
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            final Object app = app();
            if (currentLevel(app) == level) {
                return null;
            }
            callSites.appControllerSetEditLevel().invoke(app, Integer.valueOf(level.ordinal() + 1));
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
            final ModelEditLevel actual = currentLevel(app);
            if (actual != level) {
                throw new IllegalStateException(
                        "Cubism model edit-level write did not persist: expected " + level + ", actual " + actual);
            }
            return null;
        });
    }

    private Object app() {
        return callSites.appControllerInstance().invokeStatic();
    }

    private ModelEditLevel currentLevel(final Object app) {
        final Object value = callSites.appControllerEditLevel().invoke(app);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Cubism model edit-level state is unavailable.");
        }
        final int index = number.intValue() - 1;
        final ModelEditLevel[] levels = ModelEditLevel.values();
        if (index < 0 || index >= levels.length) {
            throw new IllegalStateException("Unsupported Cubism model edit level: " + number.intValue());
        }
        return levels[index];
    }

    private void requireAuthorization(
            final String capabilityId, final java.util.Set<String> aliases, final String label) {
        if (!resolver.authorizesFeature(
                EditorModelEditLevelReadSelectorContract.ADAPTER_SLICE_ID, capabilityId, aliases)) {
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
