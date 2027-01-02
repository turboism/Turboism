package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.*;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorModelEditLevelReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelEditLevelWriteSelectorContract;
import dev.turboism.sdk.cubism.model.ModelEditLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class EditorModelEditLevelAccessTest {

    @Test
    void readsAndSwitchesTheCurrentModelEditLevelThroughTheHostCommand() {
        final Host host = Host.install(new Fixture("model-a"));
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        assertEquals(ModelEditLevel.LEVEL_1, model.editLevel());
        model.setEditLevel(ModelEditLevel.LEVEL_3);

        assertEquals(ModelEditLevel.LEVEL_3, model.editLevel());
        assertEquals(1, host.commandCalls);
        model.setEditLevel(ModelEditLevel.LEVEL_3);
        assertEquals(1, host.commandCalls, "unchanged level must not invoke the host command");
    }

    @Test
    void offEdtReadsAndWritesRunHostEditLevelMethodsOnEdt() throws Exception {
        final Host host = Host.install(new Fixture("model-a"));
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            assertEquals(
                    ModelEditLevel.LEVEL_1,
                    worker.submit(() -> {
                                assertFalse(SwingUtilities.isEventDispatchThread());
                                return model.editLevel();
                            })
                            .get());
            worker.submit(() -> {
                        assertFalse(SwingUtilities.isEventDispatchThread());
                        model.setEditLevel(ModelEditLevel.LEVEL_2);
                        return null;
                    })
                    .get();
        } finally {
            worker.shutdownNow();
        }
        assertTrue(host.readOnEdt);
        assertTrue(host.writeOnEdt);
    }

    @Test
    void switchingFailsClosedWithoutSeparateWriteEvidence() {
        final Host host = Host.install(new Fixture("model-a"));
        final var model = new EditorBackedCubismModelAccess(resolver(false), "session-a").active();

        assertEquals(ModelEditLevel.LEVEL_1, model.editLevel());
        assertThrows(UnsupportedOperationException.class, () -> model.setEditLevel(ModelEditLevel.LEVEL_2));
        assertEquals(0, host.commandCalls);
    }

    @Test
    void unknownHostLevelFailsClosed() {
        final Host host = Host.install(new Fixture("model-a"));
        host.editLevel = 0;
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        assertThrows(IllegalStateException.class, model::editLevel);
    }

    @Test
    void silentlyIgnoredEditLevelWriteFailsReadbackVerification() {
        final Host host = Host.install(new Fixture("model-a"));
        host.ignoreSetEditLevel = true;
        final var model = new EditorBackedCubismModelAccess(resolver(true), "session-a").active();

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> model.setEditLevel(ModelEditLevel.LEVEL_3));
        assertEquals(1, host.commandCalls);
        assertTrue(error.getMessage().contains(ModelEditLevel.LEVEL_3.name()));
        assertTrue(error.getMessage().contains(ModelEditLevel.LEVEL_1.name()));
    }

    private static VerifiedMemberResolver resolver(final boolean writeAuthorized) {
        final Set<String> capabilities = writeAuthorized
                ? Set.of(
                        "cubism.editor-model.read",
                        EditorModelEditLevelReadSelectorContract.CAPABILITY_ID,
                        EditorModelEditLevelWriteSelectorContract.CAPABILITY_ID)
                : Set.of("cubism.editor-model.read", EditorModelEditLevelReadSelectorContract.CAPABILITY_ID);
        final List<StaticSelector> selectors = new ArrayList<>(EditorSelectorCatalog.standardModelReadSelectors());
        selectors.add(method("cubism.editor-model.app-controller.edit-level", Host.class, "editLevel", "()I"));
        selectors.add(
                method("cubism.editor-model.app-controller.set-edit-level", Host.class, "commandSetEditLevel", "(I)V"));
        return TestVerifiedResolvers.create(
                "5.3.02", "adapter.editor-model.readwrite", capabilities, selectors, Host.class.getClassLoader());
    }

    static final class Fixture {
        final Document document;

        Fixture(final String id) {
            document = new Document(new ModelSource(id));
        }
    }
}
