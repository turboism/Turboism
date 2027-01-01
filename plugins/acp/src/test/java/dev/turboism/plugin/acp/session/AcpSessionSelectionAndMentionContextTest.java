package dev.turboism.plugin.acp.session;

import static dev.turboism.plugin.acp.session.AcpChatControllerTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AcpSessionSelectionAndMentionContextTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void injectsSelectionAndMentionContextAfterMarkerAndKeepsTranscriptAndHistoryClean() throws Exception {
        final TurnAwareRecordingView view = new TurnAwareRecordingView();
        final MemoryConfig config = new MemoryConfig();
        final dev.turboism.sdk.plugin.PluginLogger logger = dev.turboism.test.Stubs.noopLogger();
        final CapturingTransport transport = new CapturingTransport();
        final AcpModelEntityIndex entityIndex = new AcpModelEntityIndex();
        final AtomicReference<AcpSelectionContext> selectionRef = new AtomicReference<>(new AcpSelectionContext(
                List.of("ArtMeshHair"), Optional.of("ArtMeshHair"), Optional.empty(), Optional.of("ParamAngleX")));
        final AtomicBoolean includeSelection = new AtomicBoolean(true);
        final CountDownLatch reviewCommandIngested = new CountDownLatch(1);
        final AcpListener commandListener = new AcpListener() {
            @Override
            public void availableCommands(final AcpClient source, final String sessionId, final List<String> commands) {
                if ("session-1".equals(sessionId) && commands.contains("/review")) {
                    reviewCommandIngested.countDown();
                }
            }
        };

        final PluginContext contextWithModel = contextWithHierarchy(config, logger, temporaryDirectory);
        entityIndex.snapshot(contextWithModel);

        try (AcpClient client = new AcpClient(transport, commandListener);
                AcpChatController controller = new AcpChatController(
                        contextWithModel,
                        new AcpPluginSettings(config, logger),
                        view,
                        (spec, listener) -> client,
                        AcpChatController.REQUEST_TIMEOUT,
                        () -> "sample.cmo3",
                        entityIndex,
                        selectionRef::get,
                        includeSelection::get)) {
            bindSession(controller, client, temporaryDirectory);
            publishAvailableCommand(transport, "session-1", "review", reviewCommandIngested);

            // Turn 1: selection included + @mention -> both appended after CONTEXT_SUFFIX_MARKER.
            final String prompt1 = "Smooth weights on @ArtMeshHair for @ParamAngleX";
            controller.sendPrompt(prompt1);
            final Map<String, Object> req1 = transport.requestAt(0);
            final String wireText1 = extractPromptText(req1);
            assertTrue(wireText1.contains(AcpSessionOperations.CONTEXT_SUFFIX_MARKER));
            assertTrue(wireText1.contains("Active editor selection:"));
            assertTrue(wireText1.contains("ArtMeshHair (Hair Front, ArtMesh)"));
            assertTrue(wireText1.contains("Referenced model entities (@mentions):"));
            assertTrue(wireText1.contains("- @ArtMeshHair | name=Hair Front | kind=ArtMesh"));
            assertTrue(wireText1.contains("- @ParamAngleX | name=Angle X | kind=Parameter"));
            assertEquals(prompt1, AcpSessionOperations.stripPromptPrefix(wireText1));
            replyPrompt(transport, req1.get("id"));
            awaitTurnComplete(controller, view, 1);
            assertEquals(List.of(prompt1), List.copyOf(view.userMessages));

            // Turn 2: selection toggled off -> selection omitted, @mention still included.
            includeSelection.set(false);
            final String prompt2 = "Inspect @ArtMeshHair mesh density";
            controller.sendPrompt(prompt2);
            final Map<String, Object> req2 = transport.requestAt(1);
            final String wireText2 = extractPromptText(req2);
            assertFalse(wireText2.contains("Active editor selection:"));
            assertTrue(wireText2.contains("Referenced model entities (@mentions):"));
            assertEquals(prompt2, AcpSessionOperations.stripPromptPrefix(wireText2));
            replyPrompt(transport, req2.get("id"));
            awaitTurnComplete(controller, view, 2);

            // Turn 3: slash command -> neither selection nor @mention context injected.
            includeSelection.set(true);
            final String slash = "/review @ArtMeshHair";
            controller.sendPrompt(slash);
            final Map<String, Object> req3 = transport.requestAt(2);
            final String wireText3 = extractPromptText(req3);
            assertEquals(slash, wireText3);
            assertFalse(wireText3.contains(AcpSessionOperations.CONTEXT_SUFFIX_MARKER));
            replyPrompt(transport, req3.get("id"));
            awaitTurnComplete(controller, view, 3);
        }
    }

    @Test
    void enforcesMaxPromptCharsBudgetWhenAppendingTurnContext() throws Exception {
        final RecordingView view = new RecordingView();
        final MemoryConfig config = new MemoryConfig();
        final dev.turboism.sdk.plugin.PluginLogger logger = dev.turboism.test.Stubs.noopLogger();
        final CapturingTransport transport = new CapturingTransport();
        final AcpModelEntityIndex entityIndex = new AcpModelEntityIndex();
        final PluginContext contextWithModel = contextWithHierarchy(config, logger, temporaryDirectory);
        entityIndex.snapshot(contextWithModel);

        final AcpSelectionContext selection = new AcpSelectionContext(
                List.of("ArtMeshHair"), Optional.of("ArtMeshHair"), Optional.empty(), Optional.of("ParamAngleX"));

        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = new AcpChatController(
                        contextWithModel,
                        new AcpPluginSettings(config, logger),
                        view,
                        (spec, listener) -> client,
                        AcpChatController.REQUEST_TIMEOUT,
                        () -> "sample.cmo3",
                        entityIndex,
                        () -> selection,
                        () -> true)) {
            bindSession(controller, client, temporaryDirectory);

            // Large prompt near MAX_PROMPT_CHARS: dynamic context must be truncated to stay within MAX_PROMPT_CHARS.
            final String longPrompt = "a".repeat(AcpChatController.MAX_PROMPT_CHARS - 520) + " @ArtMeshHair";
            controller.sendPrompt(longPrompt);
            final Map<String, Object> req = transport.requestAt(0);
            final String wireText = extractPromptText(req);
            assertTrue(
                    wireText.length() <= AcpChatController.MAX_PROMPT_CHARS,
                    "wire prompt length must stay within MAX_PROMPT_CHARS, was " + wireText.length());
            assertEquals(longPrompt, AcpSessionOperations.stripPromptPrefix(wireText));
            replyPrompt(transport, req.get("id"));
            awaitSerial(controller);
        }
    }

    private static final class TurnAwareRecordingView extends RecordingView {
        private final BlockingQueue<String> turnCompletions = new LinkedBlockingQueue<>();

        @Override
        public void showPromptComplete(final String stopReason) {
            super.showPromptComplete(stopReason);
            turnCompletions.offer("complete:" + (stopReason == null ? "" : stopReason));
        }

        @Override
        public void showSessionFailure(final String localizationKey) {
            super.showSessionFailure(localizationKey);
            turnCompletions.offer("failure:" + (localizationKey == null ? "" : localizationKey));
        }

        void awaitNextTurnComplete(final int turnNumber) throws InterruptedException {
            final String completed = turnCompletions.poll(5, TimeUnit.SECONDS);
            assertTrue(completed != null, "Controller did not complete turn #" + turnNumber);
        }
    }

    private static void bindSession(final AcpChatController controller, final AcpClient client, final Path dir) {
        controller.client.set(client);
        controller.launchSpec = new AgentLaunchSpec(List.of("our-harness"), dir);
        controller.activeHarnessId = "custom";
        controller.initialPromptPending = false;
        controller.promptedTargetSdk = controller.targetSdk();
        controller.session = new AcpSession("session-1", List.of(), AcpClient.AcpCapabilities.NONE);
    }

    private static void publishAvailableCommand(
            final CapturingTransport transport,
            final String sessionId,
            final String commandName,
            final CountDownLatch ingested)
            throws Exception {
        final String line = dev.turboism.sdk.json.Json.stringify(Map.of(
                        "jsonrpc",
                        "2.0",
                        "method",
                        "session/update",
                        "params",
                        Map.of(
                                "sessionId",
                                sessionId,
                                "update",
                                Map.of(
                                        "sessionUpdate",
                                        "available_commands_update",
                                        "availableCommands",
                                        List.of(Map.of("name", commandName, "description", "Review"))))))
                + "\n";
        transport.serverStdout.write(line.getBytes(StandardCharsets.UTF_8));
        transport.serverStdout.flush();
        assertTrue(ingested.await(5, TimeUnit.SECONDS), "ACP client did not ingest available command: " + commandName);
    }

    private static void awaitSerial(final AcpChatController controller) throws Exception {
        controller.serial.submit(() -> {}).get(5, TimeUnit.SECONDS);
    }

    private static void awaitTurnComplete(
            final AcpChatController controller, final TurnAwareRecordingView view, final int expectedUserMessages)
            throws Exception {
        view.awaitNextTurnComplete(expectedUserMessages);
        awaitSerial(controller);
        assertFalse(controller.prompting, "Controller must not remain prompting after turn #" + expectedUserMessages);
        assertTrue(
                view.userMessages.size() >= expectedUserMessages,
                "Expected at least " + expectedUserMessages + " user messages, got " + view.userMessages.size());
    }

    private static String extractPromptText(final Map<String, Object> request) {
        final Map<String, Object> params = object(request.get("params"));
        final List<Object> blocks = list(params.get("prompt"));
        return (String) object(blocks.get(0)).get("text");
    }

    private static void replyPrompt(final CapturingTransport transport, final Object id) throws Exception {
        final String line = dev.turboism.sdk.json.Json.stringify(
                        Map.of("jsonrpc", "2.0", "id", id, "result", Map.of("stopReason", "end_turn")))
                + "\n";
        transport.serverStdout.write(line.getBytes(StandardCharsets.UTF_8));
        transport.serverStdout.flush();
    }

    private static PluginContext contextWithHierarchy(
            final MemoryConfig config, final dev.turboism.sdk.plugin.PluginLogger logger, final Path root) {
        final HierarchyNode rootNode = new HierarchyNode(
                new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
        final HierarchyNode mesh = new HierarchyNode(
                new ModelObjectId("ArtMeshHair"),
                "Hair Front",
                HierarchyNode.Kind.ART_MESH,
                Optional.of(rootNode.id()),
                List.of());
        final HierarchyNode param = new HierarchyNode(
                new ModelObjectId("ParamAngleX"),
                "Angle X",
                HierarchyNode.Kind.PARAMETER,
                Optional.of(rootNode.id()),
                List.of());
        final ModelHierarchyQueryService hierarchyService = new ModelHierarchyQueryService() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public Optional<ModelHierarchy> currentHierarchy() {
                return Optional.of(new ModelHierarchy(rootNode, List.of(rootNode, mesh, param)));
            }

            @Override
            public List<HierarchyNode> childrenOf(final ModelObjectId id) {
                return List.of();
            }

            @Override
            public Optional<HierarchyNode> findNode(final ModelObjectId id) {
                return Optional.empty();
            }
        };
        final PluginPaths paths = FakePluginPaths.builder(root.resolve("data/dev.turboism.plugin.acp"))
                .configDir(root.resolve("config/dev.turboism.plugin.acp"))
                .stateDir(root.resolve("state/dev.turboism.plugin.acp"))
                .cacheDir(root.resolve("cache/dev.turboism.plugin.acp"))
                .build();
        final UiScheduler directUi = new dev.turboism.test.ui.FakeDirectUiScheduler();
        final PluginServiceDirectory services = PluginServices.builder()
                .install(ModelHierarchyQueryService.class, hierarchyService)
                .build();
        final CubismFacade cubismFacade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> CubismModelAccess.unavailable();
                    case "activeModelDocument" -> Optional.empty();
                    default -> null;
                });
        return new FakePluginContext() {
            @Override
            public dev.turboism.sdk.config.PluginConfigRegistry config() {
                return config;
            }

            @Override
            public dev.turboism.sdk.plugin.PluginLogger logger() {
                return logger;
            }

            @Override
            public PluginPaths paths() {
                return paths;
            }

            @Override
            public UiScheduler uiScheduler() {
                return directUi;
            }

            @Override
            public PluginServiceDirectory services() {
                return services;
            }

            @Override
            public CubismFacade cubism() {
                return cubismFacade;
            }
        };
    }
}
