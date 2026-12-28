package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.ui.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class McpAnimationResourceAndCollectedExportTest {

    @Test
    void readsAndMutatesAnimationResourcesAndRelinksWithReadGrant() {
        final var fixture = new ResourceFixture();
        final var all = fixture.call(McpAnimationDomain.RESOURCE_READ, Map.of());
        assertEquals(true, all.get("ok"));
        assertEquals("Demo.can3", all.get("animationName"));
        assertEquals(2, all.get("totalCount"));
        assertEquals(1, all.get("brokenCount"));
        assertEquals(2, ((List<?>) all.get("entries")).size());
        assertEquals(1, ((List<?>) all.get("brokenEntries")).size());

        final var brokenOnly = fixture.call(McpAnimationDomain.RESOURCE_READ, Map.of("onlyBroken", true));
        assertEquals(true, brokenOnly.get("ok"));
        assertEquals(1, ((List<?>) brokenOnly.get("entries")).size());

        // RENAME_RESOURCE
        final var renamed = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of(
                        "operationId",
                        "op-rename-res",
                        "action",
                        "RENAME_RESOURCE",
                        "resourceGuid",
                        "res-1",
                        "newName",
                        "HeroRenamed"));
        assertEquals(true, renamed.get("ok"));
        assertEquals("HeroRenamed", fixture.entries.get("res-1").name());

        // Idempotent replay does not re-execute
        final var replay = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of(
                        "operationId",
                        "op-rename-res",
                        "action",
                        "RENAME_RESOURCE",
                        "resourceGuid",
                        "res-1",
                        "newName",
                        "HeroRenamed"));
        assertEquals(renamed, replay);
        assertEquals(1, fixture.renameCalls);

        // RELINK_RESOURCE with authorized READ grant
        final String readGrantId = fixture.issueReadGrant("fixed.wav");
        final var relinked = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of(
                        "operationId",
                        "op-relink",
                        "action",
                        "RELINK_RESOURCE",
                        "resourceGuid",
                        "res-2",
                        "grantId",
                        readGrantId));
        assertEquals(true, relinked.get("ok"));
        assertFalse(fixture.entries.get("res-2").isBroken());

        // CREATE_GROUP, RENAME_GROUP, MOVE_ENTRY, REMOVE_GROUP
        final var created = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of("operationId", "op-create-grp", "action", "CREATE_GROUP", "name", "SFX", "index", 0));
        assertEquals(true, created.get("ok"));
        final String createdGuid = (String) created.get("createdGuid");
        assertNotNull(createdGuid);

        final var renamedGrp = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of(
                        "operationId",
                        "op-rename-grp",
                        "action",
                        "RENAME_GROUP",
                        "groupGuid",
                        createdGuid,
                        "newName",
                        "AudioFX"));
        assertEquals(true, renamedGrp.get("ok"));
        assertEquals("AudioFX", fixture.groups.get(createdGuid).name());

        final var moved = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of(
                        "operationId",
                        "op-move",
                        "action",
                        "MOVE_ENTRY",
                        "entryGuid",
                        "res-2",
                        "targetGroupGuid",
                        createdGuid,
                        "index",
                        0));
        assertEquals(true, moved.get("ok"));

        final var removed = fixture.call(
                McpAnimationDomain.RESOURCE_WRITE,
                Map.of("operationId", "op-remove-grp", "action", "REMOVE_GROUP", "groupGuid", createdGuid));
        assertEquals(true, removed.get("ok"));
        assertFalse(fixture.groups.containsKey(createdGuid));
    }

    @Test
    void collectedExportPlansExecutesEmitsJobEventAndSupportsDirectoryAndZipFormats() {
        final var fixture = new CollectedExportFixture();

        // DIRECTORY bundle flow (requires bundleScoped=true WRITE .can3 grant)
        final var dirPlan = fixture.plan("col-dir-1", "DIRECTORY", true, "collected.can3");
        assertEquals(true, dirPlan.get("ok"));
        assertEquals("DIRECTORY", dirPlan.get("format"));
        assertEquals("NOT_CHECKED", dirPlan.get("writeAdmission"));
        assertEquals(0, fixture.executedRequests.size());

        @SuppressWarnings("unchecked")
        final Map<String, Object> dirExecuteReq = (Map<String, Object>) dirPlan.get("executeRequest");
        final var started = fixture.call(McpAnimationExportDomain.COLLECTED_EXECUTE, dirExecuteReq);
        assertEquals("QUEUED", started.get("phase"));
        fixture.worker.runNext();

        final var done = fixture.call(
                McpAnimationExportDomain.COLLECTED_RESULT, Map.of("operationId", "col-dir-1", McpJobAwait.PARAM, 100));
        assertEquals("WRITTEN", done.get("outcome"));
        assertEquals(true, done.get("fileWriteConfirmed"));
        assertEquals(1, fixture.executedRequests.size());
        final EditorFileCommandRequest capturedDir = fixture.executedRequests.get(0);
        assertEquals(EditorFileCommand.EXPORT_COLLECTED_ANIMATION, capturedDir.command());
        final var dirOpts =
                (EditorCollectedAnimationExportOptions) capturedDir.options().orElseThrow();
        assertFalse(dirOpts.archiveAsZip());
        assertEquals(1, fixture.events.size());
        assertEquals("export.collected", fixture.events.get(0).domain());
        assertEquals("WRITTEN", fixture.events.get(0).state());
        assertTrue(fixture.events.get(0).ok());

        // ZIP archive flow (requires bundleScoped=false WRITE .zip grant)
        final var zipPlan = fixture.plan("col-zip-1", "ZIP", false, "collected.zip");
        @SuppressWarnings("unchecked")
        final Map<String, Object> zipExecuteReq = (Map<String, Object>) zipPlan.get("executeRequest");
        fixture.call(McpAnimationExportDomain.COLLECTED_EXECUTE, zipExecuteReq);
        fixture.worker.runNext();
        final var zipDone = fixture.call(McpAnimationExportDomain.COLLECTED_RESULT, Map.of("operationId", "col-zip-1"));
        assertEquals("WRITTEN", zipDone.get("outcome"));
        final var zipOpts = (EditorCollectedAnimationExportOptions)
                fixture.executedRequests.get(1).options().orElseThrow();
        assertTrue(zipOpts.archiveAsZip());

        // Cancel before write
        final var cancelPlan = fixture.plan("col-cancel-1", "ZIP", false, "cancel.zip");
        @SuppressWarnings("unchecked")
        final Map<String, Object> cancelReq = (Map<String, Object>) cancelPlan.get("executeRequest");
        fixture.call(McpAnimationExportDomain.COLLECTED_EXECUTE, cancelReq);
        fixture.call(McpAnimationExportDomain.COLLECTED_CANCEL, Map.of("operationId", "col-cancel-1"));
        fixture.worker.runNext();
        final var cancelled =
                fixture.call(McpAnimationExportDomain.COLLECTED_RESULT, Map.of("operationId", "col-cancel-1"));
        assertEquals("CANCELLED", cancelled.get("outcome"));
        assertEquals(2, fixture.executedRequests.size());
    }

    private static final class ResourceFixture {
        final Map<String, AnimationResourceGroup> groups = new LinkedHashMap<>();
        final Map<String, AnimationResourceEntry> entries = new LinkedHashMap<>();
        final McpFileGrantDomainTest.Fixture grants = new McpFileGrantDomainTest.Fixture();
        final McpAnimationDomain domain;
        final McpToolCatalog catalog;
        int renameCalls = 0;
        int groupSeq = 1;

        ResourceFixture() {
            groups.put(
                    "root-1",
                    new AnimationResourceGroup(
                            "root-1", "Root", Optional.empty(), List.of("res-1", "res-2"), List.of()));
            entries.put(
                    "res-1",
                    new AnimationResourceEntry(
                            "res-1",
                            "hero.cmo3",
                            Optional.empty(),
                            Optional.of("root-1"),
                            AnimationResourceKind.MODEL,
                            Optional.of("/work/hero.cmo3"),
                            true,
                            true,
                            List.of(new AnimationResourceTrackRef("s1", "Scene 1", "t1", "Hero"))));
            entries.put(
                    "res-2",
                    new AnimationResourceEntry(
                            "res-2",
                            "missing.wav",
                            Optional.empty(),
                            Optional.of("root-1"),
                            AnimationResourceKind.SOUND,
                            Optional.of("/work/missing.wav"),
                            false,
                            false,
                            List.of()));

            final AnimationDocument document = new AnimationDocument() {
                @Override
                public String animationName() {
                    return "Demo.can3";
                }

                @Override
                public int sceneCount() {
                    return 1;
                }

                @Override
                public List<String> sceneNames() {
                    return List.of("Scene 1");
                }

                @Override
                public Optional<String> currentSceneName() {
                    return Optional.of("Scene 1");
                }

                @Override
                public AnimationResourceTree resources() {
                    final List<AnimationResourceEntry> all = List.copyOf(entries.values());
                    final List<AnimationResourceEntry> broken = all.stream()
                            .filter(AnimationResourceEntry::isBroken)
                            .toList();
                    return new AnimationResourceTree(Optional.of("root-1"), List.copyOf(groups.values()), all, broken);
                }

                @Override
                public AnimationResourceEntry renameResource(final String resourceGuid, final String newName) {
                    renameCalls++;
                    final AnimationResourceEntry cur = entries.get(resourceGuid);
                    final AnimationResourceEntry updated = new AnimationResourceEntry(
                            cur.guid(),
                            newName,
                            Optional.of(newName),
                            cur.parentGroupGuid(),
                            cur.kind(),
                            cur.sourcePath(),
                            cur.valid(),
                            cur.available(),
                            cur.referencingTracks());
                    entries.put(resourceGuid, updated);
                    return updated;
                }

                @Override
                public AnimationResourceEntry relinkResource(final String resourceGuid, final UserFileHandle file) {
                    final AnimationResourceEntry cur = entries.get(resourceGuid);
                    final AnimationResourceEntry updated = new AnimationResourceEntry(
                            cur.guid(),
                            "fixed.wav",
                            cur.customName(),
                            cur.parentGroupGuid(),
                            cur.kind(),
                            Optional.of("/relinked/fixed.wav"),
                            true,
                            true,
                            cur.referencingTracks());
                    entries.put(resourceGuid, updated);
                    return updated;
                }

                @Override
                public AnimationResourceGroup createResourceGroup(
                        final String parentGroupGuid, final String name, final int index) {
                    final String guid = "grp-" + (groupSeq++);
                    final AnimationResourceGroup created = new AnimationResourceGroup(
                            guid, name, Optional.ofNullable(parentGroupGuid), List.of(), List.of());
                    groups.put(guid, created);
                    return created;
                }

                @Override
                public AnimationResourceGroup renameResourceGroup(final String groupGuid, final String newName) {
                    final AnimationResourceGroup cur = groups.get(groupGuid);
                    final AnimationResourceGroup updated = new AnimationResourceGroup(
                            cur.guid(), newName, cur.parentGroupGuid(), cur.childEntryGuids(), cur.childGroupGuids());
                    groups.put(groupGuid, updated);
                    return updated;
                }

                @Override
                public void moveResourceEntry(final String entryGuid, final String targetGroupGuid, final int index) {
                    final AnimationResourceEntry cur = entries.get(entryGuid);
                    if (cur != null) {
                        entries.put(
                                entryGuid,
                                new AnimationResourceEntry(
                                        cur.guid(),
                                        cur.name(),
                                        cur.customName(),
                                        Optional.ofNullable(targetGroupGuid),
                                        cur.kind(),
                                        cur.sourcePath(),
                                        cur.valid(),
                                        cur.available(),
                                        cur.referencingTracks()));
                    }
                }

                @Override
                public void removeResourceGroup(final String groupGuid) {
                    groups.remove(groupGuid);
                }
            };

            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> "animationDocuments".equals(method.getName()) ? List.of(document) : null);
            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> "active".equals(method.getName()) ? model : null);
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : null);

            final var execution = new McpExecutionBridge(directUi());
            this.domain = new McpAnimationDomain(cubism, execution, grants.domain);
            this.catalog = domain.tools();
        }

        String issueReadGrant(final String fileName) {
            final String id = "read-" + fileName;
            final var args = new LinkedHashMap<>(grants.args(id));
            args.put("mode", "READ");
            args.put("allowedExtensions", List.of("wav"));
            grants.call(McpFileGrantDomain.REQUEST, args);
            final var handle = new McpFileGrantDomainTest.Handle();
            handle.mode = UserFileMode.READ;
            grants.grant(handle);
            return (String) grants.status(id).get("grantId");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String tool, final Map<String, Object> args) {
            return McpRequestRegistry.inSession(grants.session, () -> (Map<String, Object>)
                    catalog.call(tool, new LinkedHashMap<>(args)).get("structuredContent"));
        }
    }

    private static final class CollectedExportFixture {
        final McpFileGrantDomainTest.Fixture grants = new McpFileGrantDomainTest.Fixture();
        final ManualExecutor worker = new ManualExecutor();
        final List<EditorFileCommandRequest> executedRequests = new ArrayList<>();
        final List<McpJobEvent> events = new ArrayList<>();
        final McpAnimationExportDomain domain;
        final McpToolCatalog catalog;
        int grantSeq = 1;

        CollectedExportFixture() {
            final AnimationDocument document = new AnimationDocument() {
                @Override
                public String animationName() {
                    return "CollectedDemo.can3";
                }

                @Override
                public int sceneCount() {
                    return 1;
                }

                @Override
                public List<String> sceneNames() {
                    return List.of("Scene 1");
                }

                @Override
                public Optional<String> currentSceneName() {
                    return Optional.of("Scene 1");
                }

                @Override
                public AnimationResourceTree resources() {
                    final AnimationResourceEntry entry = new AnimationResourceEntry(
                            "res-1",
                            "hero.cmo3",
                            Optional.empty(),
                            Optional.of("root-1"),
                            AnimationResourceKind.MODEL,
                            Optional.of("/work/hero.cmo3"),
                            true,
                            true,
                            List.of());
                    return new AnimationResourceTree(
                            Optional.of("root-1"),
                            List.of(new AnimationResourceGroup(
                                    "root-1", "Root", Optional.empty(), List.of("res-1"), List.of())),
                            List.of(entry),
                            List.of());
                }
            };

            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> "animationDocuments".equals(method.getName()) ? List.of(document) : null);
            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> "active".equals(method.getName()) ? model : null);
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : null);
            final UserFileAccessService files = (UserFileAccessService) Proxy.newProxyInstance(
                    UserFileAccessService.class.getClassLoader(),
                    new Class<?>[] {UserFileAccessService.class},
                    (proxy, method, args) -> {
                        throw new UnsupportedOperationException(method.getName());
                    });
            final EditorCommandService commands = (EditorCommandService) Proxy.newProxyInstance(
                    EditorCommandService.class.getClassLoader(),
                    new Class<?>[] {EditorCommandService.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isAvailable" -> true;
                        case "execute" -> {
                            final EditorFileCommandRequest req = (EditorFileCommandRequest) args[0];
                            executedRequests.add(req);
                            yield new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED,
                                    req.command().id());
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            this.domain = new McpAnimationExportDomain(
                    cubism,
                    files,
                    grants.domain,
                    new McpExecutionBridge(directUi()),
                    commands,
                    System::nanoTime,
                    worker,
                    events::add);
            this.catalog = domain.tools();
        }

        Map<String, Object> plan(
                final String opId, final String format, final boolean bundleScoped, final String fileName) {
            final String id = "write-" + (grantSeq++);
            final var args = new LinkedHashMap<>(grants.args(id));
            args.put("mode", "WRITE");
            args.put("allowedExtensions", List.of(bundleScoped ? "can3" : "zip"));
            if (bundleScoped) {
                args.put("bundleScoped", true);
            }
            grants.call(McpFileGrantDomain.REQUEST, args);
            final var handle = new McpFileGrantDomainTest.Handle();
            handle.mode = UserFileMode.WRITE;
            handle.bundleGrant = bundleScoped;
            grants.grant(handle);
            final String grantId = (String) grants.status(id).get("grantId");
            return call(
                    McpAnimationExportDomain.COLLECTED_PLAN,
                    Map.of(
                            "operationId",
                            opId,
                            "grantId",
                            grantId,
                            "overwritePolicy",
                            "REPLACE_EXISTING",
                            "format",
                            format));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String tool, final Map<String, Object> args) {
            return McpRequestRegistry.inSession(grants.session, () -> (Map<String, Object>)
                    catalog.call(tool, new LinkedHashMap<>(args)).get("structuredContent"));
        }
    }

    private static UiScheduler directUi() {
        return new UiScheduler() {
            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                    final Runnable work, final java.time.Duration delay) {
                work.run();
                return () -> {};
            }
        };
    }

    private static final class ManualExecutor extends AbstractExecutorService {
        private final Queue<Runnable> queue = new ArrayDeque<>();
        private boolean shutdown;

        @Override
        public void execute(final Runnable command) {
            if (shutdown) {
                throw new RejectedExecutionException();
            }
            queue.add(command);
        }

        void runNext() {
            final Runnable next = queue.poll();
            assertNotNull(next, "Expected queued worker task");
            next.run();
        }

        @Override
        public void shutdown() {
            shutdown = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            shutdown = true;
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return shutdown;
        }

        @Override
        public boolean isTerminated() {
            return shutdown && queue.isEmpty();
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) {
            return true;
        }
    }
}
