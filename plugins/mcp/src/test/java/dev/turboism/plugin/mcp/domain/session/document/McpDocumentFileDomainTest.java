package dev.turboism.plugin.mcp.domain.session.document;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.command.*;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.*;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class McpDocumentFileDomainTest {
    @Test
    void typedSaveConsumesWriteGrantOnceAndDistinguishesPersistence() {
        var f = new Fixture();
        var args = f.request("save", f.grant(UserFileMode.WRITE));
        var output = f.save(args);
        assertEquals("EXECUTED", output.get("outcome"), output.toString());
        assertEquals("NATIVE_SAVE_REPORTED", output.get("code"));
        assertEquals(false, output.get("persistenceVerified"));
        assertEquals(false, output.get("reopenVerified"));
        assertEquals(1, f.saves);
        assertEquals(1, f.handle.closes);
        assertEquals("CONSUMED", f.grants.status("grant0").get("state"));
        assertEquals(output, f.save(args));
        assertEquals(1, f.saves);
        assertEquals(
                "NOT_APPLIED",
                f.save(f.request("other", (String) args.get("grantId"))).get("outcome"));
        assertEquals(1, f.saves);
    }

    @Test
    void readAndForeignGrantsRejectWithoutNativeWrite() {
        var f = new Fixture();
        assertEquals(
                "NOT_APPLIED",
                f.save(f.request("read", f.grant(UserFileMode.READ))).get("outcome"));
        assertEquals(0, f.saves);
        assertEquals(0, f.handle.closes);
        var id = f.grant(UserFileMode.WRITE);
        f.session = "other";
        assertEquals("NOT_APPLIED", f.save(f.request("foreign", id)).get("outcome"));
        assertEquals(0, f.saves);
    }

    @Test
    void staleDocumentModelHistoryRejectBeforeGrantConsumption() {
        for (String field : fstate().keySet()) {
            var f = new Fixture();
            var args = f.request("stale", f.grant(UserFileMode.WRITE));
            var changed = new LinkedHashMap<>(f.state);
            changed.put(field, field.startsWith("historyG") || field.equals("historyRevision") ? 9L : "other");
            f.state = changed;
            assertEquals("STALE_STATE", f.save(args).get("code"));
            assertEquals(0, f.saves);
            assertEquals(0, f.handle.closes);
        }
    }

    @Test
    void secondStateCheckRejectsRaceAfterConsumingGrantAndReleasesIt() {
        var f = new Fixture();
        var args = f.request("race", f.grant(UserFileMode.WRITE));
        f.changeAtRead = 2;
        assertEquals("STALE_STATE", f.save(args).get("code"));
        assertEquals(0, f.saves);
        assertEquals(1, f.handle.closes);
    }

    @Test
    void failedAndExceptionalNativeResultsRemainUnknownAndCannotReplay() {
        for (boolean throwsFailure : List.of(false, true)) {
            var f = new Fixture();
            f.status = EditorCommandResult.Status.FAILED;
            f.throwNative = throwsFailure;
            var args = f.request("lost", f.grant(UserFileMode.WRITE));
            var output = f.save(args);
            assertEquals("OUTCOME_UNKNOWN", output.get("outcome"));
            assertFalse(output.toString().contains("secret"));
            assertEquals(output, f.save(args));
            assertEquals(1, f.saves);
            assertEquals(1, f.handle.closes);
        }
    }

    @Test
    void explicitNativeRejectionsDoNotClaimSave() {
        for (var status : List.of(
                EditorCommandResult.Status.UNAVAILABLE,
                EditorCommandResult.Status.REJECTED,
                EditorCommandResult.Status.PERMISSION_DENIED,
                EditorCommandResult.Status.INVALID_STATE,
                EditorCommandResult.Status.UNSUPPORTED_VERSION)) {
            var f = new Fixture();
            f.status = status;
            var result = f.save(f.request("reject", f.grant(UserFileMode.WRITE)));
            assertEquals("NOT_APPLIED", result.get("outcome"));
            assertEquals(status.name(), result.get("nativeStatus"));
            assertEquals(1, f.handle.closes);
        }
    }

    @Test
    void nativeSuccessWithChangedOrMissingStateReportsWarning() {
        for (boolean missing : List.of(false, true)) {
            var f = new Fixture();
            f.changeAtRead = 3;
            f.failState = missing;
            var output = f.save(f.request("warning", f.grant(UserFileMode.WRITE)));
            assertEquals("EXECUTED", output.get("outcome"));
            assertEquals("STATE_READBACK_WARNING", output.get("code"));
            assertEquals(false, output.get("persistenceVerified"));
        }
    }

    @Test
    void conflictingOperationAndFullResultStoreNeverWriteAgain() {
        var f = new Fixture();
        var args = f.request("first", f.grant(UserFileMode.WRITE));
        f.save(args);
        var conflict = new LinkedHashMap<>(args);
        conflict.put("grantId", "another");
        assertEquals("OPERATION_ID_CONFLICT", f.save(conflict).get("error"));
        for (int i = 1; i < McpDocumentFileDomain.MAX_OPERATIONS; i++) f.save(f.request("op" + i, "missing-grant"));
        assertEquals(
                "RESULT_STORE_FULL", f.save(f.request("full", "missing-grant")).get("error"));
        assertEquals("EXECUTED", f.save(args).get("outcome"));
        assertEquals(1, f.saves);
    }

    @Test
    void cancelBeforeUiAdmissionNeverConsumesGrant() {
        var f = new Fixture();
        f.cancelUi = true;
        var result = f.save(f.request("queued", f.grant(UserFileMode.WRITE)));
        assertEquals("NOT_APPLIED", result.get("outcome"));
        assertEquals("CANCELED_BEFORE_HOST", result.get("code"));
        assertEquals(0, f.saves);
        assertEquals(0, f.handle.closes);
    }

    @Test
    void unavailableServiceAndMissingStateDoNotConsumeGrant() {
        for (boolean noState : List.of(false, true)) {
            var f = new Fixture();
            var args = f.request("unavailable", f.grant(UserFileMode.WRITE));
            f.available = false;
            f.failState = noState;
            f.changeAtRead = noState ? 1 : 0;
            assertEquals("NOT_APPLIED", f.save(args).get("outcome"));
            assertEquals(0, f.saves);
            assertEquals(0, f.handle.closes);
        }
    }

    @Test
    void closedSchemaRejectsPathsOpenAndUnknownOverwritePolicy() {
        var f = new Fixture();
        var args = f.request("schema", f.grant(UserFileMode.WRITE));
        for (String field : List.of("path", "command", "fileHandle")) {
            var modified = new LinkedHashMap<>(args);
            modified.put(field, "open");
            assertThrows(IllegalArgumentException.class, () -> f.save(modified));
        }
        var invalidOverwrite = new LinkedHashMap<>(args);
        invalidOverwrite.put("overwritePolicy", "OVERWRITE_ANYTHING");
        assertThrows(IllegalArgumentException.class, () -> f.save(invalidOverwrite));
        assertEquals(0, f.saves);
    }

    @Test
    void saveAsAcceptsExplicitReplaceExistingPolicy() {
        var f = new Fixture();
        f.expectedOverwritePolicy = EditorOverwritePolicy.REPLACE_EXISTING;
        var args = new LinkedHashMap<>(f.request("replace-save", f.grant(UserFileMode.WRITE)));
        args.put("overwritePolicy", "REPLACE_EXISTING");
        var output = f.save(args);
        assertEquals("EXECUTED", output.get("outcome"), output.toString());
        assertEquals(1, f.saves);
        assertEquals(output, f.result("replace-save"));
    }

    @Test
    void guardedInPlaceSaveValidatesStateAndReplaysViaFileResult() {
        var f = new Fixture();
        f.commandId = EditorCommand.SAVE.id();
        var args =
                Map.<String, Object>of("operationId", "save-in-place", "expectedState", new LinkedHashMap<>(f.state));
        var output = f.call(McpDocumentFileDomain.SAVE, args);
        assertEquals("EXECUTED", output.get("outcome"), output.toString());
        assertEquals("NATIVE_SAVE_REPORTED", output.get("code"));
        assertEquals(1, f.directSaves);
        assertEquals(output, f.call(McpDocumentFileDomain.SAVE, args));
        assertEquals(output, f.result("save-in-place"));
        assertEquals(1, f.directSaves);

        var staleState = new LinkedHashMap<>(f.state);
        staleState.put("historyRevision", 99L);
        var stale =
                f.call(McpDocumentFileDomain.SAVE, Map.of("operationId", "save-stale", "expectedState", staleState));
        assertEquals("NOT_APPLIED", stale.get("outcome"));
        assertEquals("STALE_STATE", stale.get("code"));
        assertEquals(1, f.directSaves);
    }

    @Test
    void runningResultsRemainDirectAndStateInputsAreImmutable() {
        var f = new Fixture();
        var args = f.request("running", f.grant(UserFileMode.WRITE));
        f.onNative = () -> assertEquals("RUNNING", f.save(args).get("outcome"));
        assertEquals("EXECUTED", f.save(args).get("outcome"));
        assertEquals(1, f.saves);
    }

    @Test
    void nativeCommandMismatchDoesNotMasqueradeAsSuccessfulSave() {
        var f = new Fixture();
        f.commandId = "open";
        var output = f.save(f.request("mismatch", f.grant(UserFileMode.WRITE)));
        assertEquals("OUTCOME_UNKNOWN", output.get("outcome"));
        assertEquals("RESULT_COMMAND_MISMATCH", output.get("code"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void queuedQueryIsDirectAndAdmittedStateDoesNotAliasCallerMap() {
        var f = new Fixture();
        var args = f.request("queued-read", f.grant(UserFileMode.WRITE));
        f.beforeUi = () -> ((Map<String, Object>) args.get("expectedState")).put("documentId", "mutated-client-map");
        assertEquals("EXECUTED", f.save(args).get("outcome"));
        assertEquals(1, f.saves);
    }

    @Test
    void saveRejectsGrantWhoseAuthorizedExtensionIsNotModelOnly() {
        var f = new Fixture();
        var args = new LinkedHashMap<>(f.grants.args("image"));
        args.put("mode", "WRITE");
        args.put("allowedExtensions", List.of("png", "cmo3"));
        f.grants.call(McpFileGrantDomain.REQUEST, args);
        var handle = new McpFileGrantDomainTest.Handle();
        handle.mode = UserFileMode.WRITE;
        f.grants.grant(handle);
        String grant = (String) f.grants.status("image").get("grantId");
        assertEquals("NOT_APPLIED", f.save(f.request("wrong-extension", grant)).get("outcome"));
        assertEquals(0, f.saves);
        assertEquals(0, handle.closes);
    }

    @Test
    void openConsumesReadGrantOnceAndNeverClaimsReadinessOrPersistence() {
        for (boolean empty : List.of(false, true)) {
            var f = new Fixture();
            if (empty) {
                f.inventory.docs.clear();
                f.inventory.active = null;
                f.inventory.projectId = null;
            }
            var args = f.openRequest("open", f.grant(UserFileMode.READ));
            var out = f.call(McpDocumentFileDomain.OPEN, args);
            assertEquals("EXECUTED", out.get("outcome"), out.toString());
            assertEquals("NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS", out.get("code"));
            assertEquals(false, out.get("reopenVerified"));
            assertEquals(false, out.get("persistenceVerified"));
            assertFalse(out.containsKey("authoringReady"));
            assertEquals(1, f.handle.closes);
            f.inventory.noReads = true;
            assertEquals(out, f.call(McpDocumentFileDomain.OPEN, args));
            assertEquals(1, f.saves);
            assertEquals(
                    "OPERATION_ID_CONFLICT", f.save(f.request("open", "unused")).get("error"));
        }
    }

    @Test
    void emptyInventoryDoesNotBypassCommandServiceAvailabilityOrConsumeGrant() {
        var f = new Fixture();
        f.inventory.docs.clear();
        f.inventory.active = null;
        f.inventory.projectId = null;
        var args = f.openRequest("no-command-surface", f.grant(UserFileMode.READ));
        f.available = false;
        assertEquals("UNAVAILABLE", f.call(McpDocumentFileDomain.OPEN, args).get("code"));
        assertEquals(0, f.saves);
        assertEquals(0, f.handle.closes);
        assertEquals("GRANTED", f.grants.status("grant0").get("state"));
    }

    @Test
    void openRejectsWriteForeignAndStaleGrantsOrInventories() {
        for (String mode : List.of("write", "foreign", "stale", "expired", "race", "ttl-race")) {
            var f = new Fixture();
            var args = f.openRequest(mode, f.grant(mode.equals("write") ? UserFileMode.WRITE : UserFileMode.READ));
            switch (mode) {
                case "foreign" -> f.session = "foreign";
                case "stale" -> f.inventory.revision++;
                case "expired" -> f.inventory.now += McpDocumentLifecycleDomain.TTL;
                case "race" -> f.onAvailable = () -> f.inventory.revision++;
                case "ttl-race" -> f.onAvailable = () -> f.inventory.now += McpDocumentLifecycleDomain.TTL;
            }
            assertEquals("NOT_APPLIED", f.call(McpDocumentFileDomain.OPEN, args).get("outcome"), mode);
            assertEquals(0, f.saves);
            assertEquals(mode.endsWith("race") ? 1 : 0, f.handle.closes, mode);
        }
    }

    @Test
    void openUnknownAndCancelledRequestsAreNeverReplayed() {
        for (String mode : List.of("failed", "mismatch", "throw", "cancel")) {
            var f = new Fixture();
            var args = f.openRequest(mode, f.grant(UserFileMode.READ));
            switch (mode) {
                case "failed" -> f.status = EditorCommandResult.Status.FAILED;
                case "mismatch" -> f.commandId = "save.as";
                case "throw" -> f.throwNative = true;
                case "cancel" -> f.cancelUi = true;
            }
            var out = f.call(McpDocumentFileDomain.OPEN, args);
            assertEquals(mode.equals("cancel") ? "NOT_APPLIED" : "OUTCOME_UNKNOWN", out.get("outcome"));
            assertEquals(out, f.call(McpDocumentFileDomain.OPEN, args));
            assertEquals(mode.equals("cancel") ? 0 : 1, f.saves);
        }
    }

    @Test
    void openAdvertisesExactlyTheSdkDeclaredReleases() {
        var f = new Fixture();
        var support = f.tools.registration(McpDocumentFileDomain.OPEN).versionSupport();

        assertEquals("cubism.editor-ui.top-menu", support.providerCapabilityId());
        assertEquals(
                EditorFileCommand.OPEN.supportedVersions().stream().sorted().toList(),
                support.supportedVersions(),
                "the plugin must publish the SDK declaration instead of restating versions");
        assertEquals(
                dev.turboism.plugin.mcp.support.ReviewedVersions.since("5.0.00").size(),
                support.supportedVersions().size(),
                "every reviewed release admits the typed open");
        assertEquals(support.supportedVersions(), support.operations().get(0).supportedVersions());
    }

    @Test
    void openAcceptsPsdGrantAndRejectsUnsupportedExtensions() {
        var f = new Fixture();
        f.inventory.docs.clear();
        f.inventory.active = null;
        f.inventory.projectId = null;
        var psdOut = f.call(
                McpDocumentFileDomain.OPEN, f.openRequest("open-psd", f.grant(UserFileMode.READ, List.of("psd"))));
        assertEquals("EXECUTED", psdOut.get("outcome"), psdOut.toString());
        assertEquals(1, f.saves);

        var pngOut = f.call(
                McpDocumentFileDomain.OPEN, f.openRequest("open-png", f.grant(UserFileMode.READ, List.of("png"))));
        assertEquals("NOT_APPLIED", pngOut.get("outcome"), pngOut.toString());
        assertEquals(1, f.saves);

        var savePsdOut = f.save(f.request("save-psd", f.grant(UserFileMode.WRITE, List.of("psd"))));
        assertEquals("NOT_APPLIED", savePsdOut.get("outcome"), savePsdOut.toString());
        assertEquals(1, f.saves);
    }

    @Test
    void openSchemaRejectsRawPathsAndSaveOptions() {
        var f = new Fixture();
        var args = f.openRequest("schema-open", "ungranted");
        for (String field : List.of("path", "fileHandle", "expectedState", "overwritePolicy")) {
            var bad = new LinkedHashMap<>(args);
            bad.put(field, "forbidden");
            assertThrows(IllegalArgumentException.class, () -> f.call(McpDocumentFileDomain.OPEN, bad));
        }
        assertEquals(0, f.saves);
    }

    @Test
    void can3OpenAndSaveAsWithDocumentSnapshotIdWorkEndToEnd() {
        var f = new Fixture();
        var openOut = f.call(
                McpDocumentFileDomain.OPEN, f.openRequest("open-can3", f.grant(UserFileMode.READ, List.of("can3"))));
        assertEquals("EXECUTED", openOut.get("outcome"), openOut.toString());
        assertEquals(1, f.saves);

        f.command = EditorFileCommand.SAVE_AS;
        f.commandId = EditorFileCommand.SAVE_AS.id();
        String snap = f.snapshotId();
        var saveCan3 = f.save(Map.of(
                "operationId",
                "save-can3",
                "grantId",
                f.grant(UserFileMode.WRITE, List.of("can3")),
                "overwritePolicy",
                "REJECT_EXISTING",
                "documentSnapshotId",
                snap));
        assertEquals("EXECUTED", saveCan3.get("outcome"), saveCan3.toString());
        assertEquals(2, f.saves);
    }

    @Test
    void embeddedModelExportRequiresBundleGrantAndForwardsSettings() {
        var f = new Fixture();
        f.command = EditorFileCommand.EXPORT_EMBEDDED_MODEL;
        f.commandId = EditorFileCommand.EXPORT_EMBEDDED_MODEL.id();

        // Single-file grant rejected
        var nonBundle = f.call(
                McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL,
                Map.of(
                        "operationId",
                        "emb-non-bundle",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("moc3")),
                        "overwritePolicy",
                        "REJECT_EXISTING",
                        "expectedState",
                        new LinkedHashMap<>(f.state)));
        assertEquals("NOT_APPLIED", nonBundle.get("outcome"), nonBundle.toString());
        assertEquals(0, f.saves);

        // Bundle grant accepted with typed settings
        var bundleArgs = Map.<String, Object>of(
                "operationId",
                "emb-bundle",
                "grantId",
                f.grantBundle(List.of("moc3")),
                "overwritePolicy",
                "REJECT_EXISTING",
                "expectedState",
                new LinkedHashMap<>(f.state),
                "settings",
                Map.of(
                        "targetFormat",
                        "V5_00_00",
                        "includePhysicsJson",
                        false,
                        "includeArtMeshDisplayInfo",
                        false,
                        "includeModelJson",
                        true));
        var ok = f.call(McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL, bundleArgs);
        assertEquals("EXECUTED", ok.get("outcome"), ok.toString());
        assertEquals(1, f.saves);
        assertEquals(
                McpExecutionAffinity.DIRECT,
                f.tools
                        .registration(McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL)
                        .affinity());
        var opts = (EditorEmbeddedModelExportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(Optional.of(CubismMocFormat.V5_00_00), opts.settings().targetFormat());
        assertFalse(opts.settings().includePhysicsJson());
        assertFalse(opts.settings().includeArtMeshDisplayInfo());
        assertTrue(opts.settings().includeModelJson());

        // Single-file save_as rejects bundle grant
        f.command = EditorFileCommand.SAVE_AS;
        f.commandId = EditorFileCommand.SAVE_AS.id();
        var rejectedSave = f.save(f.request("save-bundle", f.grantBundle(List.of("cmo3"))));
        assertEquals("NOT_APPLIED", rejectedSave.get("outcome"), rejectedSave.toString());
        assertEquals(1, f.saves);
    }

    @Test
    void embeddedModelExportRunsCommandOffUiThreadWithUiAdmissionAndReadback() {
        var f = new Fixture();
        f.command = EditorFileCommand.EXPORT_EMBEDDED_MODEL;
        f.commandId = EditorFileCommand.EXPORT_EMBEDDED_MODEL.id();

        var onUiThread = new java.util.concurrent.atomic.AtomicBoolean(false);
        var stateReadsOnUi = new java.util.ArrayList<Boolean>();
        var isAvailableOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
        var executeOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
        var uiRuns = new java.util.concurrent.atomic.AtomicInteger();

        var trackingExecution = new McpExecutionBridge(new UiScheduler() {
            @Override
            public Registration runOnUiThread(Runnable work) {
                uiRuns.incrementAndGet();
                boolean prev = onUiThread.getAndSet(true);
                try {
                    work.run();
                } finally {
                    onUiThread.set(prev);
                }
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                throw new AssertionError();
            }
        });

        f.onAvailable = () -> isAvailableOnUi.set(onUiThread.get());
        f.onNative = () -> executeOnUi.set(onUiThread.get());

        var trackingDomain = new McpDocumentFileDomain(
                f.commands,
                f.grants.domain,
                trackingExecution,
                () -> {
                    stateReadsOnUi.add(onUiThread.get());
                    return f.state;
                },
                f.documents);
        var trackingTools = trackingDomain.tools();
        assertEquals(
                McpExecutionAffinity.DIRECT,
                trackingTools
                        .registration(McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL)
                        .affinity());

        var args = Map.<String, Object>of(
                "operationId",
                "emb-off-ui",
                "grantId",
                f.grantBundle(List.of("moc3")),
                "overwritePolicy",
                "REJECT_EXISTING",
                "expectedState",
                new LinkedHashMap<>(f.state));
        @SuppressWarnings("unchecked")
        var out = (Map<String, Object>) McpRequestRegistry.inSession(
                        f.session, () -> trackingTools.call(McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL, args))
                .get("structuredContent");

        assertEquals("EXECUTED", out.get("outcome"), out.toString());
        assertEquals(1, f.saves);
        assertEquals(Boolean.TRUE, isAvailableOnUi.get(), "availability check must run on UI thread");
        assertEquals(Boolean.FALSE, executeOnUi.get(), "commands.execute(request) must run off UI thread");
        assertEquals(
                List.of(Boolean.TRUE, Boolean.TRUE, Boolean.TRUE),
                stateReadsOnUi,
                "pre-check, post-grant re-check, and post-execute readback must run on UI thread");
        assertEquals(3, uiRuns.get(), "expected exactly 3 short UI-thread hops (pre-check, re-check, readback)");
    }

    @Test
    void replaceModelAndReplaceModelResourceUseDirectAffinityAndRunOffUiThread() {
        for (var entry : List.of(
                Map.entry(McpDocumentFileDomain.REPLACE_MODEL, EditorFileCommand.REPLACE_MODEL),
                Map.entry(McpDocumentFileDomain.REPLACE_MODEL_RESOURCE, EditorFileCommand.REPLACE_MODEL_RESOURCE))) {
            var toolName = entry.getKey();
            var command = entry.getValue();
            var f = new Fixture();
            f.command = command;
            f.commandId = command.id();

            var onUiThread = new java.util.concurrent.atomic.AtomicBoolean(false);
            var isAvailableOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var executeOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var uiRuns = new java.util.concurrent.atomic.AtomicInteger();

            var trackingExecution = new McpExecutionBridge(new UiScheduler() {
                @Override
                public Registration runOnUiThread(Runnable work) {
                    uiRuns.incrementAndGet();
                    boolean prev = onUiThread.getAndSet(true);
                    try {
                        work.run();
                    } finally {
                        onUiThread.set(prev);
                    }
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                    throw new AssertionError();
                }
            });

            f.onAvailable = () -> isAvailableOnUi.set(onUiThread.get());
            f.onNative = () -> executeOnUi.set(onUiThread.get());

            var trackingDomain = new McpDocumentFileDomain(
                    f.commands, f.grants.domain, trackingExecution, () -> f.state, f.documents);
            var trackingTools = trackingDomain.tools();
            assertEquals(
                    McpExecutionAffinity.DIRECT,
                    trackingTools.registration(toolName).affinity(),
                    toolName + " must register with DIRECT affinity");

            var args = Map.<String, Object>of(
                    "operationId",
                    "off-ui-" + command.name(),
                    "grantId",
                    f.grant(UserFileMode.READ, List.of("cmo3")),
                    "documentSnapshotId",
                    f.snapshotId());
            @SuppressWarnings("unchecked")
            var out = (Map<String, Object>)
                    McpRequestRegistry.inSession(f.session, () -> trackingTools.call(toolName, args))
                            .get("structuredContent");

            assertEquals("EXECUTED", out.get("outcome"), toolName + ": " + out);
            assertEquals(1, f.saves);
            assertEquals(Boolean.TRUE, isAvailableOnUi.get(), toolName + " availability check must run on UI thread");
            assertEquals(
                    Boolean.FALSE, executeOnUi.get(), toolName + " commands.execute(request) must run off UI thread");
            assertEquals(
                    3,
                    uiRuns.get(),
                    toolName + " expected exactly 3 short UI-thread hops (pre-check, re-check, readback)");
        }
    }

    @Test
    void motionExportAndModelReplaceForwardTypedOptionsAndValidateSnapshot() {
        var f = new Fixture();
        f.command = EditorFileCommand.EXPORT_MOTION;
        f.commandId = EditorFileCommand.EXPORT_MOTION.id();
        String snap = f.snapshotId();
        var motionArgs = new LinkedHashMap<String, Object>();
        motionArgs.put("operationId", "exp-motion");
        motionArgs.put("grantId", f.grant(UserFileMode.WRITE, List.of("json")));
        motionArgs.put("overwritePolicy", "REJECT_EXISTING");
        motionArgs.put("documentSnapshotId", snap);
        motionArgs.put("targetTrack", Map.of("trackIndex", 1));
        motionArgs.put("outputWorkArea", true);
        motionArgs.put("parameterExportMode", "NON_FREEZE_PARAMETERS");
        motionArgs.put("partOpacityExportMode", "NON_SHY_PARTS");
        motionArgs.put("modelOpacityExportMode", "ONLY_WHEN_KEY_EXISTS");
        motionArgs.put("lipSyncExportMode", "NOT_OUTPUT");
        motionArgs.put("eyeBlinkExportMode", "ONLY_WHEN_KEY_EXISTS");
        motionArgs.put("exportEvents", false);
        motionArgs.put("bakeLipSyncAndEyeBlink", true);
        motionArgs.put("applyFrameStepping", true);
        var motionOut = f.call(McpDocumentFileDomain.EXPORT_MOTION, motionArgs);
        assertEquals("EXECUTED", motionOut.get("outcome"), motionOut.toString());
        var motionOpts = (EditorMotionExportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(EditorModelTrackTarget.byIndex(1), motionOpts.targetTrack());
        assertTrue(motionOpts.outputWorkArea());
        assertEquals(
                EditorMotionExportOptions.ParameterExportMode.NON_FREEZE_PARAMETERS, motionOpts.parameterExportMode());
        assertEquals(EditorMotionExportOptions.PartOpacityExportMode.NON_SHY_PARTS, motionOpts.partOpacityExportMode());
        assertEquals(
                EditorMotionExportOptions.CurveExportMode.ONLY_WHEN_KEY_EXISTS, motionOpts.modelOpacityExportMode());
        assertEquals(EditorMotionExportOptions.CurveExportMode.NOT_OUTPUT, motionOpts.lipSyncExportMode());
        assertEquals(EditorMotionExportOptions.CurveExportMode.ONLY_WHEN_KEY_EXISTS, motionOpts.eyeBlinkExportMode());
        assertFalse(motionOpts.exportEvents());
        assertTrue(motionOpts.bakeLipSyncAndEyeBlink());
        assertTrue(motionOpts.applyFrameStepping());

        // Invalid enum value must fail with explicit schema validation error
        var badMotionArgs = new LinkedHashMap<String, Object>();
        badMotionArgs.put("operationId", "exp-motion-invalid");
        badMotionArgs.put("grantId", f.grant(UserFileMode.WRITE, List.of("json")));
        badMotionArgs.put("overwritePolicy", "REJECT_EXISTING");
        badMotionArgs.put("documentSnapshotId", snap);
        badMotionArgs.put("parameterExportMode", "INVALID_MODE");
        var schemaError = assertThrows(
                McpToolCatalog.SchemaMismatch.class, () -> f.call(McpDocumentFileDomain.EXPORT_MOTION, badMotionArgs));
        assertTrue(schemaError.getMessage().contains("parameterExportMode"), schemaError.getMessage());
        assertTrue(schemaError.getMessage().contains("INVALID_MODE"), schemaError.getMessage());

        f.command = EditorFileCommand.IMPORT_MOTION;
        f.commandId = EditorFileCommand.IMPORT_MOTION.id();
        var importArgs = new LinkedHashMap<String, Object>();
        importArgs.put("operationId", "imp-motion-json");
        importArgs.put("grantId", f.grant(UserFileMode.READ, List.of("json")));
        importArgs.put("documentSnapshotId", f.snapshotId());
        importArgs.put("targetTrack", Map.of("trackIndex", 2));
        importArgs.put("overwriteExistingKeyframes", false);
        importArgs.put("mtnSimplificationThreshold", 0.005d);
        importArgs.put("versionMismatchPolicy", "ALLOW");
        var importOut = f.call(McpDocumentFileDomain.IMPORT_MOTION, importArgs);
        assertEquals("EXECUTED", importOut.get("outcome"), importOut.toString());
        var importOpts = (EditorMotionImportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(EditorModelTrackTarget.byIndex(2), importOpts.targetTrack());
        assertFalse(importOpts.overwriteExistingKeyframes());
        assertEquals(0.005d, importOpts.mtnSimplificationThreshold(), 1e-9);
        assertEquals(EditorMotionImportOptions.VersionMismatchPolicy.ALLOW, importOpts.versionMismatchPolicy());

        var importSchema = McpDocumentFileSchemas.definition(McpDocumentFileDomain.IMPORT_MOTION);
        String importDesc = String.valueOf(importSchema.get("description"));
        assertTrue(importDesc.contains("Undo"));
        assertTrue(importDesc.contains("AreBeziersRestricted"));
        assertTrue(importDesc.contains("overwriteExistingKeyframes"));
        assertTrue(importDesc.contains("lossless overlay merge"));

        // .mtn READ grant accepted; WRITE grant and disallowed extension rejected
        var importMtnOut = f.call(
                McpDocumentFileDomain.IMPORT_MOTION,
                Map.of(
                        "operationId",
                        "imp-motion-mtn",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("mtn")),
                        "documentSnapshotId",
                        f.snapshotId()));
        assertEquals("EXECUTED", importMtnOut.get("outcome"), importMtnOut.toString());

        var wrongModeImport = f.call(
                McpDocumentFileDomain.IMPORT_MOTION,
                Map.of(
                        "operationId",
                        "imp-motion-write-rejected",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("json")),
                        "documentSnapshotId",
                        f.snapshotId()));
        assertEquals("NOT_APPLIED", wrongModeImport.get("outcome"), wrongModeImport.toString());

        var wrongExtImport = f.call(
                McpDocumentFileDomain.IMPORT_MOTION,
                Map.of(
                        "operationId",
                        "imp-motion-ext-rejected",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("cmo3")),
                        "documentSnapshotId",
                        f.snapshotId()));
        assertEquals("NOT_APPLIED", wrongExtImport.get("outcome"), wrongExtImport.toString());

        f.command = EditorFileCommand.REPLACE_MODEL;
        f.commandId = EditorFileCommand.REPLACE_MODEL.id();
        var replaceOut = f.call(
                McpDocumentFileDomain.REPLACE_MODEL,
                Map.of(
                        "operationId",
                        "rep-model",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("cmo3")),
                        "documentSnapshotId",
                        f.snapshotId(),
                        "targetTrack",
                        Map.of("trackId", "track-guid-2")));
        assertEquals("EXECUTED", replaceOut.get("outcome"), replaceOut.toString());
        var trackOpts =
                (EditorModelTrackSelectionOptions) f.lastRequest.options().orElseThrow();
        assertEquals(EditorModelTrackTarget.byId("track-guid-2"), trackOpts.targetTrack());

        f.command = EditorFileCommand.REPLACE_MODEL_RESOURCE;
        f.commandId = EditorFileCommand.REPLACE_MODEL_RESOURCE.id();
        var replaceResOut = f.call(
                McpDocumentFileDomain.REPLACE_MODEL_RESOURCE,
                Map.of(
                        "operationId",
                        "rep-res",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("cmo3")),
                        "documentSnapshotId",
                        f.snapshotId(),
                        "targetTrack",
                        Map.of("trackIndex", 0)));
        assertEquals("EXECUTED", replaceResOut.get("outcome"), replaceResOut.toString());
        assertEquals(
                EditorModelTrackTarget.byIndex(0),
                ((EditorModelTrackSelectionOptions) f.lastRequest.options().orElseThrow()).targetTrack());
    }

    @Test
    void allFourteenFileCommandToolsAreRegisteredWithVersionFloors() {
        var f = new Fixture();
        for (String tool : List.of(
                McpDocumentFileDomain.OPEN,
                McpDocumentFileDomain.IMPORT_PSD,
                McpDocumentFileDomain.REIMPORT_PSD,
                McpDocumentFileDomain.SAVE_AS,
                McpDocumentFileDomain.CSV_EXPORT_MODEL_IDS,
                McpDocumentFileDomain.CSV_IMPORT_MODEL_IDS,
                McpDocumentFileDomain.CSV_EXPORT_PARAMETERS,
                McpDocumentFileDomain.CSV_IMPORT_PARAMETERS,
                McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS,
                McpDocumentFileDomain.EXPORT_MODEL_AS_PNG,
                McpDocumentFileDomain.EXPORT_MODEL_AS_PSD,
                McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL,
                McpDocumentFileDomain.EXPORT_AS_TEMPLATE,
                McpDocumentFileDomain.APPLY_MODELING_TEMPLATE,
                McpDocumentFileDomain.EXPORT_MOTION,
                McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION,
                McpDocumentFileDomain.REPLACE_MODEL,
                McpDocumentFileDomain.REPLACE_MODEL_RESOURCE,
                McpDocumentFileDomain.EXPORT_PART_PACKAGE,
                McpDocumentFileDomain.IMPORT_PART_PACKAGE,
                McpDocumentFileDomain.INSPECT_PART_PACKAGE)) {
            assertNotNull(f.tools.registration(tool), "missing tool: " + tool);
        }
        assertEquals(
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.supportedVersions().stream()
                        .sorted()
                        .toList(),
                f.tools
                        .registration(McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION)
                        .versionSupport()
                        .supportedVersions());
        assertEquals(
                EditorFileCommand.EXPORT_AS_TEMPLATE.supportedVersions().stream()
                        .sorted()
                        .toList(),
                f.tools
                        .registration(McpDocumentFileDomain.EXPORT_AS_TEMPLATE)
                        .versionSupport()
                        .supportedVersions());
    }

    @Test
    void exportPhysicsSettingsSchemaAndIgnorePhysicsFpsForwardCleanlyToSdk() {
        var def = McpDocumentFileSchemas.definition(McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS);
        @SuppressWarnings("unchecked")
        var props = (Map<String, Object>) ((Map<String, Object>) def.get("inputSchema")).get("properties");
        assertTrue(props.containsKey("ignorePhysicsFps"));

        var f = new Fixture();
        f.command = EditorFileCommand.EXPORT_PHYSICS_SETTINGS;
        f.commandId = EditorFileCommand.EXPORT_PHYSICS_SETTINGS.id();

        var defaultOut = f.call(
                McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS,
                Map.of(
                        "operationId",
                        "export-physics-default",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("json")),
                        "expectedState",
                        f.state,
                        "overwritePolicy",
                        "REJECT_EXISTING"));
        assertEquals("EXECUTED", defaultOut.get("outcome"), defaultOut.toString());
        assertEquals(Optional.empty(), f.lastRequest.options());

        var ignoreTrueOut = f.call(
                McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS,
                Map.of(
                        "operationId",
                        "export-physics-ignore-true",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("json")),
                        "expectedState",
                        f.state,
                        "overwritePolicy",
                        "REJECT_EXISTING",
                        "ignorePhysicsFps",
                        true));
        assertEquals("EXECUTED", ignoreTrueOut.get("outcome"), ignoreTrueOut.toString());
        assertEquals(
                Optional.of(new EditorFileCommandOptions.PhysicsSettingsExportOptions(true)), f.lastRequest.options());

        var ignoreFalseOut = f.call(
                McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS,
                Map.of(
                        "operationId",
                        "export-physics-ignore-false",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("json")),
                        "expectedState",
                        f.state,
                        "overwritePolicy",
                        "REJECT_EXISTING",
                        "ignorePhysicsFps",
                        false));
        assertEquals("EXECUTED", ignoreFalseOut.get("outcome"), ignoreFalseOut.toString());
        assertEquals(
                Optional.of(new EditorFileCommandOptions.PhysicsSettingsExportOptions(false)), f.lastRequest.options());
    }

    @Test
    void csvParameterSchemasAndOptionsParserForwardReplaceExistingAndEmptyGuid() {
        var importDef = McpDocumentFileSchemas.definition(McpDocumentFileDomain.CSV_IMPORT_PARAMETERS);
        @SuppressWarnings("unchecked")
        var importProps = (Map<String, Object>) ((Map<String, Object>) importDef.get("inputSchema")).get("properties");
        assertTrue(importProps.containsKey("replaceExisting"));

        var exportDef = McpDocumentFileSchemas.definition(McpDocumentFileDomain.CSV_EXPORT_PARAMETERS);
        @SuppressWarnings("unchecked")
        var exportProps = (Map<String, Object>) ((Map<String, Object>) exportDef.get("inputSchema")).get("properties");
        assertTrue(exportProps.containsKey("emptyGuid"));

        var f = new Fixture();
        f.command = EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER;
        f.commandId = EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER.id();

        var importDefaultOut = f.call(
                McpDocumentFileDomain.CSV_IMPORT_PARAMETERS,
                Map.of(
                        "operationId",
                        "csv-import-param-default",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("csv")),
                        "expectedState",
                        f.state));
        assertEquals("EXECUTED", importDefaultOut.get("outcome"), importDefaultOut.toString());
        assertEquals(Optional.empty(), f.lastRequest.options());

        var importReplaceOut = f.call(
                McpDocumentFileDomain.CSV_IMPORT_PARAMETERS,
                Map.of(
                        "operationId",
                        "csv-import-param-replace",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("csv")),
                        "expectedState",
                        f.state,
                        "replaceExisting",
                        true));
        assertEquals("EXECUTED", importReplaceOut.get("outcome"), importReplaceOut.toString());
        assertEquals(
                Optional.of(new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, true)),
                f.lastRequest.options());

        var importReplaceFalseOut = f.call(
                McpDocumentFileDomain.CSV_IMPORT_PARAMETERS,
                Map.of(
                        "operationId",
                        "csv-import-param-replace-false",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("csv")),
                        "expectedState",
                        f.state,
                        "replaceExisting",
                        false));
        assertEquals("EXECUTED", importReplaceFalseOut.get("outcome"), importReplaceFalseOut.toString());
        assertEquals(
                Optional.of(new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, false)),
                f.lastRequest.options());

        assertEquals(
                Optional.of(new EditorCsvParameterImportOptions(EditorCsvEncoding.SHIFT_JIS, true)),
                McpCsvOptionsParser.parse(
                        EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                        Map.of("encoding", "SHIFT_JIS", "replaceExisting", true)));

        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(
                        McpDocumentFileDomain.CSV_IMPORT_PARAMETERS,
                        Map.of(
                                "operationId",
                                "csv-import-param-invalid",
                                "grantId",
                                f.grant(UserFileMode.READ, List.of("csv")),
                                "expectedState",
                                f.state,
                                "replaceExisting",
                                "yes")));

        f.command = EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER;
        f.commandId = EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER.id();

        var exportDefaultOut = f.call(
                McpDocumentFileDomain.CSV_EXPORT_PARAMETERS,
                Map.of(
                        "operationId",
                        "csv-export-param-default",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("csv")),
                        "expectedState",
                        f.state,
                        "overwritePolicy",
                        "REJECT_EXISTING"));
        assertEquals("EXECUTED", exportDefaultOut.get("outcome"), exportDefaultOut.toString());
        assertEquals(Optional.empty(), f.lastRequest.options());

        var exportEmptyGuidOut = f.call(
                McpDocumentFileDomain.CSV_EXPORT_PARAMETERS,
                Map.of(
                        "operationId",
                        "csv-export-param-empty-guid",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("csv")),
                        "expectedState",
                        f.state,
                        "overwritePolicy",
                        "REJECT_EXISTING",
                        "emptyGuid",
                        true));
        assertEquals("EXECUTED", exportEmptyGuidOut.get("outcome"), exportEmptyGuidOut.toString());
        assertEquals(
                Optional.of(new EditorCsvParameterExportOptions(EditorCsvEncoding.UTF_8, true)),
                f.lastRequest.options());

        var exportEmptyGuidFalseOut = f.call(
                McpDocumentFileDomain.CSV_EXPORT_PARAMETERS,
                Map.of(
                        "operationId",
                        "csv-export-param-empty-guid-false",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("csv")),
                        "expectedState",
                        f.state,
                        "overwritePolicy",
                        "REJECT_EXISTING",
                        "emptyGuid",
                        false));
        assertEquals("EXECUTED", exportEmptyGuidFalseOut.get("outcome"), exportEmptyGuidFalseOut.toString());
        assertEquals(
                Optional.of(new EditorCsvParameterExportOptions(EditorCsvEncoding.UTF_8, false)),
                f.lastRequest.options());

        assertEquals(
                Optional.of(new EditorCsvParameterExportOptions(EditorCsvEncoding.SHIFT_JIS, true)),
                McpCsvOptionsParser.parse(
                        EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                        Map.of("encoding", "SHIFT_JIS", "emptyGuid", true)));

        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(
                        McpDocumentFileDomain.CSV_EXPORT_PARAMETERS,
                        Map.of(
                                "operationId",
                                "csv-export-param-invalid",
                                "grantId",
                                f.grant(UserFileMode.WRITE, List.of("csv")),
                                "expectedState",
                                f.state,
                                "overwritePolicy",
                                "REJECT_EXISTING",
                                "emptyGuid",
                                123)));
    }

    @Test
    void exportModelAsPngAndPsdForwardOptionalBackgroundColor() {
        var f = new Fixture();
        f.expectedOverwritePolicy = EditorOverwritePolicy.REPLACE_EXISTING;

        // PNG default transparent background
        f.commandId = EditorParameterizedCommand.EXPORT_MODEL_AS_PNG.id();
        var pngDefaultArgs = new LinkedHashMap<>(f.request("png-default", f.grant(UserFileMode.WRITE, List.of("png"))));
        pngDefaultArgs.put("overwritePolicy", "REPLACE_EXISTING");
        pngDefaultArgs.put("widthPixels", 1024);
        pngDefaultArgs.put("heightPixels", 768);
        var pngDefaultOut = f.call(McpDocumentFileDomain.EXPORT_MODEL_AS_PNG, pngDefaultArgs);
        assertEquals("EXECUTED", pngDefaultOut.get("outcome"));
        var pngDefaultReq = (EditorExportModelAsPngRequest) f.lastParameterizedRequest;
        assertEquals(1024, pngDefaultReq.widthPixels());
        assertEquals(768, pngDefaultReq.heightPixels());
        assertTrue(pngDefaultReq.backgroundColor().isEmpty());

        // PNG with #RRGGBB hex string backgroundColor
        var pngHexArgs = new LinkedHashMap<>(f.request("png-hex", f.grant(UserFileMode.WRITE, List.of("png"))));
        pngHexArgs.put("overwritePolicy", "REPLACE_EXISTING");
        pngHexArgs.put("widthPixels", 512);
        pngHexArgs.put("heightPixels", 512);
        pngHexArgs.put("backgroundColor", "#336699");
        var pngHexOut = f.call(McpDocumentFileDomain.EXPORT_MODEL_AS_PNG, pngHexArgs);
        assertEquals("EXECUTED", pngHexOut.get("outcome"));
        var pngHexReq = (EditorExportModelAsPngRequest) f.lastParameterizedRequest;
        assertTrue(pngHexReq.backgroundColor().isPresent());
        var pngHexColor = pngHexReq.backgroundColor().get();
        assertEquals(0x33 / 255.0f, pngHexColor.red(), 1e-6f);
        assertEquals(0x66 / 255.0f, pngHexColor.green(), 1e-6f);
        assertEquals(0x99 / 255.0f, pngHexColor.blue(), 1e-6f);
        assertEquals(1.0f, pngHexColor.alpha(), 1e-6f);

        // PSD with RGBA object backgroundColor (alpha omitted -> 1.0) and #RRGGBBAA hex string
        f.commandId = EditorParameterizedCommand.EXPORT_MODEL_AS_PSD.id();
        var psdRgbaArgs = new LinkedHashMap<>(f.request("psd-rgba", f.grant(UserFileMode.WRITE, List.of("psd"))));
        psdRgbaArgs.put("overwritePolicy", "REPLACE_EXISTING");
        psdRgbaArgs.put("widthPixels", 2048);
        psdRgbaArgs.put("heightPixels", 2048);
        psdRgbaArgs.put("backgroundColor", Map.of("red", 0.5, "green", 0.25, "blue", 0.75));
        var psdRgbaOut = f.call(McpDocumentFileDomain.EXPORT_MODEL_AS_PSD, psdRgbaArgs);
        assertEquals("EXECUTED", psdRgbaOut.get("outcome"));
        var psdRgbaReq = (EditorExportModelAsPsdRequest) f.lastParameterizedRequest;
        assertEquals(
                Optional.of(new dev.turboism.sdk.cubism.model.Color(0.5f, 0.25f, 0.75f, 1.0f)),
                psdRgbaReq.backgroundColor());

        var psdHexAlphaArgs =
                new LinkedHashMap<>(f.request("psd-hex-alpha", f.grant(UserFileMode.WRITE, List.of("psd"))));
        psdHexAlphaArgs.put("overwritePolicy", "REPLACE_EXISTING");
        psdHexAlphaArgs.put("widthPixels", 1024);
        psdHexAlphaArgs.put("heightPixels", 1024);
        psdHexAlphaArgs.put("backgroundColor", "#FF0080CC");
        var psdHexAlphaOut = f.call(McpDocumentFileDomain.EXPORT_MODEL_AS_PSD, psdHexAlphaArgs);
        assertEquals("EXECUTED", psdHexAlphaOut.get("outcome"));
        var psdHexAlphaReq = (EditorExportModelAsPsdRequest) f.lastParameterizedRequest;
        assertTrue(psdHexAlphaReq.backgroundColor().isPresent());
        var psdColor = psdHexAlphaReq.backgroundColor().get();
        assertEquals(1.0f, psdColor.red(), 1e-6f);
        assertEquals(0.0f, psdColor.green(), 1e-6f);
        assertEquals(0x80 / 255.0f, psdColor.blue(), 1e-6f);
        assertEquals(0xCC / 255.0f, psdColor.alpha(), 1e-6f);

        // Result lookup works for parameterized file exports
        assertEquals("EXECUTED", f.result("psd-hex-alpha").get("outcome"));
    }

    @Test
    void exportModelAsPngAndPsdUseDirectAffinityAndBracketOnlyStateChecksOnUiThread() {
        for (var entry : List.of(
                Map.entry(McpDocumentFileDomain.EXPORT_MODEL_AS_PNG, EditorParameterizedCommand.EXPORT_MODEL_AS_PNG),
                Map.entry(McpDocumentFileDomain.EXPORT_MODEL_AS_PSD, EditorParameterizedCommand.EXPORT_MODEL_AS_PSD))) {
            String toolName = entry.getKey();
            EditorParameterizedCommand command = entry.getValue();
            String ext = command == EditorParameterizedCommand.EXPORT_MODEL_AS_PNG ? "png" : "psd";

            var f = new Fixture();
            f.commandId = command.id();
            f.expectedOverwritePolicy = EditorOverwritePolicy.REPLACE_EXISTING;

            var onUiThread = new java.util.concurrent.atomic.AtomicBoolean(false);
            var stateReadsOnUi = new ArrayList<Boolean>();
            var isAvailableOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var executeOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var uiRuns = new java.util.concurrent.atomic.AtomicInteger();

            var trackingExecution = new McpExecutionBridge(new UiScheduler() {
                @Override
                public Registration runOnUiThread(Runnable work) {
                    uiRuns.incrementAndGet();
                    boolean prev = onUiThread.getAndSet(true);
                    try {
                        work.run();
                    } finally {
                        onUiThread.set(prev);
                    }
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                    throw new AssertionError();
                }
            });

            f.onAvailable = () -> isAvailableOnUi.set(onUiThread.get());
            f.onNative = () -> executeOnUi.set(onUiThread.get());

            var trackingDomain = new McpDocumentFileDomain(
                    f.commands,
                    f.grants.domain,
                    trackingExecution,
                    () -> {
                        stateReadsOnUi.add(onUiThread.get());
                        return f.state;
                    },
                    f.documents);
            var trackingTools = trackingDomain.tools();
            assertEquals(
                    McpExecutionAffinity.DIRECT,
                    trackingTools.registration(toolName).affinity(),
                    toolName + " must declare DIRECT affinity");

            var args = new LinkedHashMap<>(f.request("off-ui-" + ext, f.grant(UserFileMode.WRITE, List.of(ext))));
            args.put("overwritePolicy", "REPLACE_EXISTING");
            args.put("widthPixels", 512);
            args.put("heightPixels", 512);
            @SuppressWarnings("unchecked")
            var out = (Map<String, Object>)
                    McpRequestRegistry.inSession(f.session, () -> trackingTools.call(toolName, args))
                            .get("structuredContent");

            assertEquals("EXECUTED", out.get("outcome"), out.toString());
            assertEquals(1, f.saves);
            assertEquals(Boolean.TRUE, isAvailableOnUi.get(), "availability check must run on UI thread");
            assertEquals(Boolean.FALSE, executeOnUi.get(), "commands.execute(request) must run off UI thread");
            assertEquals(List.of(Boolean.TRUE, Boolean.TRUE, Boolean.TRUE), stateReadsOnUi);
            assertEquals(3, uiRuns.get(), "expected 3 short UI hops (pre-check, pre-commit check, post readback)");
        }
    }

    @Test
    void importSceneFromAnimationSchemaAndOptionsForwardCleanlyToSdk() {
        var def = McpDocumentFileSchemas.definition(McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION);
        String description = String.valueOf(def.get("description"));
        assertFalse(description.contains("no Undo"), "description must not claim 'no Undo'");
        assertTrue(description.contains("Undo"), "description must document Undo");
        @SuppressWarnings("unchecked")
        var props = (Map<String, Object>) ((Map<String, Object>) def.get("inputSchema")).get("properties");
        assertTrue(props.containsKey("sceneNames"));
        assertTrue(props.containsKey("sceneGuids"));
        assertTrue(props.containsKey("tagSuffix"));
        assertTrue(props.containsKey("openImportedScenes"));

        // Default call without optional params passes Optional.empty()
        var f = new Fixture();
        f.command = EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION;
        f.commandId = EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.id();
        var defaultOut = f.call(
                McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION,
                Map.of(
                        "operationId",
                        "import-scene-default",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("can3")),
                        "documentSnapshotId",
                        f.snapshotId()));
        assertEquals("EXECUTED", defaultOut.get("outcome"), defaultOut.toString());
        assertEquals(Optional.empty(), f.lastRequest.options());
        assertEquals(
                McpExecutionAffinity.DIRECT,
                f.tools
                        .registration(McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION)
                        .affinity());

        // Explicit options call forwards EditorSceneImportOptions
        var optionsOut = f.call(
                McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION,
                Map.of(
                        "operationId",
                        "import-scene-options",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("can3")),
                        "documentSnapshotId",
                        f.snapshotId(),
                        "sceneNames",
                        List.of("Intro", "Outro"),
                        "sceneGuids",
                        List.of("guid-1"),
                        "tagSuffix",
                        "v2",
                        "openImportedScenes",
                        true));
        assertEquals("EXECUTED", optionsOut.get("outcome"), optionsOut.toString());
        var parsed = (EditorSceneImportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(List.of("Intro", "Outro"), parsed.sceneNames());
        assertEquals(List.of("guid-1"), parsed.sceneGuids());
        assertEquals(Optional.of("v2"), parsed.tagSuffix());
        assertTrue(parsed.openImportedScenes());

        // Invalid filter inputs (blank / duplicate) are rejected before dispatch
        int savesBefore = f.saves;
        assertThrows(
                IllegalArgumentException.class,
                () -> f.call(
                        McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION,
                        Map.of(
                                "operationId",
                                "import-scene-blank",
                                "grantId",
                                f.grant(UserFileMode.READ, List.of("can3")),
                                "documentSnapshotId",
                                f.snapshotId(),
                                "sceneNames",
                                List.of("   "))));
        assertThrows(
                IllegalArgumentException.class,
                () -> f.call(
                        McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION,
                        Map.of(
                                "operationId",
                                "import-scene-dup",
                                "grantId",
                                f.grant(UserFileMode.READ, List.of("can3")),
                                "documentSnapshotId",
                                f.snapshotId(),
                                "sceneGuids",
                                List.of("guid-1", "guid-1"))));
        assertEquals(savesBefore, f.saves);
    }

    @Test
    void importSceneFromAnimationRunsCommandOffUiThreadWithUiAdmissionAndReadback() {
        var f = new Fixture();
        f.command = EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION;
        f.commandId = EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.id();

        var onUiThread = new java.util.concurrent.atomic.AtomicBoolean(false);
        var stateReadsOnUi = new java.util.ArrayList<Boolean>();
        var isAvailableOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
        var executeOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
        var uiRuns = new java.util.concurrent.atomic.AtomicInteger();

        var trackingExecution = new McpExecutionBridge(new UiScheduler() {
            @Override
            public Registration runOnUiThread(Runnable work) {
                uiRuns.incrementAndGet();
                boolean prev = onUiThread.getAndSet(true);
                try {
                    work.run();
                } finally {
                    onUiThread.set(prev);
                }
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                throw new AssertionError();
            }
        });

        f.onAvailable = () -> isAvailableOnUi.set(onUiThread.get());
        f.onNative = () -> executeOnUi.set(onUiThread.get());

        var trackingDomain = new McpDocumentFileDomain(
                f.commands,
                f.grants.domain,
                trackingExecution,
                () -> {
                    stateReadsOnUi.add(onUiThread.get());
                    return f.state;
                },
                f.documents);
        var trackingTools = trackingDomain.tools();
        assertEquals(
                McpExecutionAffinity.DIRECT,
                trackingTools
                        .registration(McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION)
                        .affinity());

        var args = Map.<String, Object>of(
                "operationId",
                "import-scene-off-ui",
                "grantId",
                f.grant(UserFileMode.READ, List.of("can3")),
                "documentSnapshotId",
                f.snapshotId());
        @SuppressWarnings("unchecked")
        var out = (Map<String, Object>) McpRequestRegistry.inSession(
                        f.session, () -> trackingTools.call(McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION, args))
                .get("structuredContent");

        assertEquals("EXECUTED", out.get("outcome"), out.toString());
        assertEquals(1, f.saves);
        assertEquals(Boolean.TRUE, isAvailableOnUi.get(), "availability check must run on UI thread");
        assertEquals(Boolean.FALSE, executeOnUi.get(), "commands.execute(request) must run off UI thread");
        assertEquals(List.of(Boolean.TRUE), stateReadsOnUi, "post-execute state readback must run on UI thread");
        assertEquals(3, uiRuns.get(), "expected exactly 3 short UI-thread hops (pre-check, re-check, readback)");
    }

    @Test
    void replaceModelToolSchemasDocumentUndoResourceSyncAndWritePermission() {
        for (String tool : List.of(McpDocumentFileDomain.REPLACE_MODEL, McpDocumentFileDomain.REPLACE_MODEL_RESOURCE)) {
            String description =
                    String.valueOf(McpDocumentFileSchemas.definition(tool).get("description"));
            assertFalse(description.contains("no Undo"), tool + " description must not claim 'no Undo'");
            assertTrue(description.contains("Undo transaction"), tool + " description must document Undo transaction");
            assertTrue(description.contains("cubism.write"), tool + " description must document cubism.write");
        }
        String replaceModelDesc = String.valueOf(McpDocumentFileSchemas.definition(McpDocumentFileDomain.REPLACE_MODEL)
                .get("description"));
        assertTrue(replaceModelDesc.contains("CResourceManager"));
        String replaceResourceDesc =
                String.valueOf(McpDocumentFileSchemas.definition(McpDocumentFileDomain.REPLACE_MODEL_RESOURCE)
                        .get("description"));
        assertTrue(replaceResourceDesc.contains("resource map"));
    }

    @Test
    void reimportPsdValidatesModeTargetsExpectedStateGrantsAndReplay() {
        var f = new Fixture();
        f.command = EditorFileCommand.REIMPORT_PSD;
        f.commandId = EditorFileCommand.REIMPORT_PSD.id();

        // 1. REPLACE_RAW_IMAGES happy path + operationId replay + file_result
        var replaceArgs = Map.<String, Object>of(
                "operationId",
                "reimport-replace-1",
                "grantId",
                f.grant(UserFileMode.READ, List.of("psd")),
                "expectedState",
                fstate(),
                "mode",
                "REPLACE_RAW_IMAGES",
                "rawImageIds",
                List.of("raw-1", "raw-2"));
        var replaceOut = f.call(McpDocumentFileDomain.REIMPORT_PSD, replaceArgs);
        assertEquals(true, replaceOut.get("ok"), replaceOut.toString());
        assertEquals("EXECUTED", replaceOut.get("outcome"));
        assertEquals(1, f.saves);
        var replaceOpts = (EditorPsdReimportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(EditorPsdReimportOptions.Mode.REPLACE_RAW_IMAGES, replaceOpts.mode());
        assertEquals(
                List.of(
                        new dev.turboism.sdk.cubism.id.RawImageId("raw-1"),
                        new dev.turboism.sdk.cubism.id.RawImageId("raw-2")),
                replaceOpts.targetRawImageIds());

        // Exact operationId replay returns retained result without re-running
        var replayOut = f.call(McpDocumentFileDomain.REIMPORT_PSD, replaceArgs);
        assertEquals("EXECUTED", replayOut.get("outcome"));
        assertEquals(1, f.saves);

        var resultOut = f.call(McpDocumentFileDomain.RESULT, Map.of("operationId", "reimport-replace-1"));
        assertEquals("EXECUTED", resultOut.get("outcome"));

        // 2. ADD_AS_NEW_LAYERED_IMAGE happy path without rawImageIds
        var addArgs = Map.<String, Object>of(
                "operationId",
                "reimport-add-1",
                "grantId",
                f.grant(UserFileMode.READ, List.of("psd")),
                "expectedState",
                fstate(),
                "mode",
                "ADD_AS_NEW_LAYERED_IMAGE");
        var addOut = f.call(McpDocumentFileDomain.REIMPORT_PSD, addArgs);
        assertEquals("EXECUTED", addOut.get("outcome"), addOut.toString());
        assertEquals(2, f.saves);
        assertEquals(
                McpExecutionAffinity.DIRECT,
                f.tools.registration(McpDocumentFileDomain.REIMPORT_PSD).affinity());
        var addOpts = (EditorPsdReimportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(EditorPsdReimportOptions.Mode.ADD_AS_NEW_LAYERED_IMAGE, addOpts.mode());
        assertTrue(addOpts.targetRawImageIds().isEmpty());
        assertEquals(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, addOpts.blendModePolicy());

        // 2b. ADD_AS_NEW_LAYERED_IMAGE with explicit FORCE_5_2_EARLIER blendModePolicy
        var addForce52Args = Map.<String, Object>of(
                "operationId",
                "reimport-add-force52",
                "grantId",
                f.grant(UserFileMode.READ, List.of("psd")),
                "expectedState",
                fstate(),
                "mode",
                "ADD_AS_NEW_LAYERED_IMAGE",
                "blendModePolicy",
                "FORCE_5_2_EARLIER");
        var addForce52Out = f.call(McpDocumentFileDomain.REIMPORT_PSD, addForce52Args);
        assertEquals("EXECUTED", addForce52Out.get("outcome"), addForce52Out.toString());
        assertEquals(3, f.saves);
        var addForce52Opts = (EditorPsdReimportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(PsdBlendModePolicy.FORCE_5_2_EARLIER, addForce52Opts.blendModePolicy());

        // 2c. REPLACE_RAW_IMAGES rejects explicit FORCE_5_2_EARLIER
        assertThrows(
                IllegalArgumentException.class,
                () -> f.call(
                        McpDocumentFileDomain.REIMPORT_PSD,
                        Map.of(
                                "operationId",
                                "reimport-replace-force52",
                                "grantId",
                                f.grant(UserFileMode.READ, List.of("psd")),
                                "expectedState",
                                fstate(),
                                "mode",
                                "REPLACE_RAW_IMAGES",
                                "rawImageIds",
                                List.of("raw-1"),
                                "blendModePolicy",
                                "FORCE_5_2_EARLIER")));

        // 3. Stale expectedState rejected without mutating
        var staleState = new LinkedHashMap<>(fstate());
        staleState.put("historyRevision", 999L);
        var staleOut = f.call(
                McpDocumentFileDomain.REIMPORT_PSD,
                Map.of(
                        "operationId",
                        "reimport-stale",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("psd")),
                        "expectedState",
                        staleState,
                        "mode",
                        "ADD_AS_NEW_LAYERED_IMAGE"));
        assertEquals("NOT_APPLIED", staleOut.get("outcome"));
        assertEquals("STALE_STATE", staleOut.get("code"));
        assertEquals(3, f.saves);

        // 4. Non-PSD grant and non-READ grant rejected without mutating
        var wrongExtOut = f.call(
                McpDocumentFileDomain.REIMPORT_PSD,
                Map.of(
                        "operationId",
                        "reimport-wrong-ext",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("cmo3")),
                        "expectedState",
                        fstate(),
                        "mode",
                        "ADD_AS_NEW_LAYERED_IMAGE"));
        assertEquals("NOT_APPLIED", wrongExtOut.get("outcome"));
        assertEquals(3, f.saves);

        var wrongModeGrantOut = f.call(
                McpDocumentFileDomain.REIMPORT_PSD,
                Map.of(
                        "operationId",
                        "reimport-write-grant",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("psd")),
                        "expectedState",
                        fstate(),
                        "mode",
                        "ADD_AS_NEW_LAYERED_IMAGE"));
        assertEquals("NOT_APPLIED", wrongModeGrantOut.get("outcome"));
        assertEquals(3, f.saves);

        // 5. Invalid target combinations rejected before mutation
        assertThrows(
                IllegalArgumentException.class,
                () -> f.call(
                        McpDocumentFileDomain.REIMPORT_PSD,
                        Map.of(
                                "operationId",
                                "reimport-missing-targets",
                                "grantId",
                                f.grant(UserFileMode.READ, List.of("psd")),
                                "expectedState",
                                fstate(),
                                "mode",
                                "REPLACE_RAW_IMAGES")));
        assertThrows(
                IllegalArgumentException.class,
                () -> f.call(
                        McpDocumentFileDomain.REIMPORT_PSD,
                        Map.of(
                                "operationId",
                                "reimport-add-with-targets",
                                "grantId",
                                f.grant(UserFileMode.READ, List.of("psd")),
                                "expectedState",
                                fstate(),
                                "mode",
                                "ADD_AS_NEW_LAYERED_IMAGE",
                                "rawImageIds",
                                List.of("raw-1"))));
        assertEquals(3, f.saves);
    }

    @Test
    void importPsdPassesOptionalBlendModePolicyAndPreviewReductionRatio() {
        var f = new Fixture();
        f.command = EditorFileCommand.OPEN;
        f.commandId = EditorFileCommand.OPEN.id();

        // 1. Omitted optional arguments preserve empty options (default behavior)
        var defaultOut = f.call(
                McpDocumentFileDomain.IMPORT_PSD,
                Map.of(
                        "operationId",
                        "import-psd-default",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("psd")),
                        "documentSnapshotId",
                        f.snapshotId()));
        assertEquals("EXECUTED", defaultOut.get("outcome"), defaultOut.toString());
        assertTrue(f.lastRequest.options().isEmpty());

        // 2. Explicit blendModePolicy and previewReductionRatio build EditorPsdImportOptions
        var explicitOut = f.call(
                McpDocumentFileDomain.IMPORT_PSD,
                Map.of(
                        "operationId",
                        "import-psd-explicit",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("psd")),
                        "documentSnapshotId",
                        f.snapshotId(),
                        "blendModePolicy",
                        "FORCE_5_2_EARLIER",
                        "previewReductionRatio",
                        4));
        assertEquals("EXECUTED", explicitOut.get("outcome"), explicitOut.toString());
        var explicitOpts = (EditorPsdImportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(PsdBlendModePolicy.FORCE_5_2_EARLIER, explicitOpts.blendModePolicy());
        assertEquals(java.util.OptionalInt.of(4), explicitOpts.previewReductionRatio());

        // 3. previewReductionRatio alone defaults blendModePolicy to FOLLOW_TARGET_VERSION
        var ratioOnlyOut = f.call(
                McpDocumentFileDomain.IMPORT_PSD,
                Map.of(
                        "operationId",
                        "import-psd-ratio-only",
                        "grantId",
                        f.grant(UserFileMode.READ, List.of("psd")),
                        "documentSnapshotId",
                        f.snapshotId(),
                        "previewReductionRatio",
                        2));
        assertEquals("EXECUTED", ratioOnlyOut.get("outcome"), ratioOnlyOut.toString());
        var ratioOnlyOpts = (EditorPsdImportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, ratioOnlyOpts.blendModePolicy());
        assertEquals(java.util.OptionalInt.of(2), ratioOnlyOpts.previewReductionRatio());
    }

    @Test
    void partPackageExportImportAndInspectValidateGrantsExpectedStateOptionsAndReplay() {
        var f = new Fixture();

        // 1. Export .cmp3 happy path + replay + DIRECT affinity
        f.command = EditorFileCommand.EXPORT_MODEL_PART_PACKAGE;
        f.commandId = EditorFileCommand.EXPORT_MODEL_PART_PACKAGE.id();
        f.expectedOverwritePolicy = EditorOverwritePolicy.REPLACE_EXISTING;
        var exportArgs = Map.<String, Object>of(
                "operationId",
                "cmp3-export-1",
                "grantId",
                f.grant(UserFileMode.WRITE, List.of("cmp3")),
                "expectedState",
                fstate(),
                "overwritePolicy",
                "REPLACE_EXISTING",
                "partIds",
                List.of("PartHead", "PartHair"),
                "includeDescendants",
                false);
        var exportOut = f.call(McpDocumentFileDomain.EXPORT_PART_PACKAGE, exportArgs);
        assertEquals(true, exportOut.get("ok"), exportOut.toString());
        assertEquals("EXECUTED", exportOut.get("outcome"));
        assertEquals(1, f.saves);
        assertEquals(
                McpExecutionAffinity.DIRECT,
                f.tools.registration(McpDocumentFileDomain.EXPORT_PART_PACKAGE).affinity());
        var exportOpts =
                (EditorModelPartPackageExportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(
                List.of(
                        new dev.turboism.sdk.cubism.model.PartId("PartHead"),
                        new dev.turboism.sdk.cubism.model.PartId("PartHair")),
                exportOpts.partIds());
        assertFalse(exportOpts.includeDescendants());
        assertEquals(exportOut, f.call(McpDocumentFileDomain.EXPORT_PART_PACKAGE, exportArgs));
        assertEquals(1, f.saves);

        // Wrong extension rejected for export
        var exportWrongExt = f.call(
                McpDocumentFileDomain.EXPORT_PART_PACKAGE,
                Map.of(
                        "operationId",
                        "cmp3-export-wrong-ext",
                        "grantId",
                        f.grant(UserFileMode.WRITE, List.of("cmo3")),
                        "expectedState",
                        fstate(),
                        "overwritePolicy",
                        "REJECT_EXISTING",
                        "partIds",
                        List.of("PartHead")));
        assertEquals("NOT_APPLIED", exportWrongExt.get("outcome"));
        assertEquals(1, f.saves);

        // 2. Import .cmp3 happy path + DIRECT affinity + options parsing
        f.command = EditorFileCommand.IMPORT_MODEL_PART_PACKAGE;
        f.commandId = EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.id();
        f.expectedOverwritePolicy = EditorOverwritePolicy.REJECT_EXISTING;
        var importArgs = Map.<String, Object>of(
                "operationId",
                "cmp3-import-1",
                "grantId",
                f.grant(UserFileMode.READ, List.of("cmp3")),
                "expectedState",
                fstate(),
                "targetParentPartId",
                "PartRoot",
                "conflictPolicy",
                "FAIL_ON_ID_CONFLICT");
        var importOut = f.call(McpDocumentFileDomain.IMPORT_PART_PACKAGE, importArgs);
        assertEquals(true, importOut.get("ok"), importOut.toString());
        assertEquals("EXECUTED", importOut.get("outcome"));
        assertEquals(2, f.saves);
        assertEquals(
                McpExecutionAffinity.DIRECT,
                f.tools.registration(McpDocumentFileDomain.IMPORT_PART_PACKAGE).affinity());
        var importOpts =
                (EditorModelPartPackageImportOptions) f.lastRequest.options().orElseThrow();
        assertEquals(
                Optional.of(new dev.turboism.sdk.cubism.model.PartId("PartRoot")), importOpts.targetParentPartId());
        assertEquals(
                EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT, importOpts.conflictPolicy());
        assertEquals(importOut, f.call(McpDocumentFileDomain.IMPORT_PART_PACKAGE, importArgs));
        assertEquals(2, f.saves);

        // 3. Read-only inspect .cmp3
        var inspectOut = f.call(
                McpDocumentFileDomain.INSPECT_PART_PACKAGE,
                Map.of("grantId", f.grant(UserFileMode.READ, List.of("cmp3"))));
        assertEquals(true, inspectOut.get("ok"), inspectOut.toString());
        assertEquals(50300L, ((Number) inspectOut.get("formatBuildVersion")).longValue());
        assertEquals(50305, ((Number) inspectOut.get("hostFormatBuildVersion")).intValue());
        assertEquals(true, inspectOut.get("compatibleWithHost"));
        assertEquals(List.of("PartHead"), inspectOut.get("partIds"));
        assertEquals(List.of("ParamAngleX"), inspectOut.get("parameterIds"));
        assertEquals(
                McpExecutionAffinity.DIRECT,
                f.tools.registration(McpDocumentFileDomain.INSPECT_PART_PACKAGE).affinity());

        // Non-cmp3 grant rejected for inspect
        var inspectWrongExt = f.call(
                McpDocumentFileDomain.INSPECT_PART_PACKAGE,
                Map.of("grantId", f.grant(UserFileMode.READ, List.of("cmo3"))));
        assertEquals(false, inspectWrongExt.get("ok"));
    }

    @Test
    void reimportPsdDispatchesNativeExecutionOffUiThreadWhileCheckingStateOnUiThread() {
        var f = new Fixture();
        f.command = EditorFileCommand.REIMPORT_PSD;
        f.commandId = EditorFileCommand.REIMPORT_PSD.id();
        var uiRuns = new java.util.concurrent.atomic.AtomicInteger();
        var onUiThread = new java.util.concurrent.atomic.AtomicBoolean();
        var nativeSawUiThread = new java.util.concurrent.atomic.AtomicBoolean(true);
        var execution = new McpExecutionBridge(new UiScheduler() {
            public Registration runOnUiThread(Runnable work) {
                uiRuns.incrementAndGet();
                onUiThread.set(true);
                try {
                    work.run();
                } finally {
                    onUiThread.set(false);
                }
                return () -> {};
            }

            public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                throw new AssertionError();
            }
        });
        f.onNative = () -> nativeSawUiThread.set(onUiThread.get());
        var tools =
                new McpDocumentFileDomain(f.commands, f.grants.domain, execution, () -> f.state, f.documents).tools();

        var args = Map.<String, Object>of(
                "operationId",
                "reimport-off-edt",
                "grantId",
                f.grant(UserFileMode.READ, List.of("psd")),
                "expectedState",
                fstate(),
                "mode",
                "ADD_AS_NEW_LAYERED_IMAGE");
        @SuppressWarnings("unchecked")
        var out = (Map<String, Object>)
                McpRequestRegistry.inSession(f.session, () -> tools.call(McpDocumentFileDomain.REIMPORT_PSD, args))
                        .get("structuredContent");

        assertEquals("EXECUTED", out.get("outcome"), out.toString());
        assertFalse(nativeSawUiThread.get(), "REIMPORT_PSD must invoke commands.execute off the UI thread");
        assertEquals(3, uiRuns.get(), "pre-check, second state check, and post-readback must still run on UI thread");
    }

    @Test
    void templateExportAndApplyDispatchOffUiThreadAndPreserveAdmissionAndReadbackSemantics() {
        for (var spec : List.of(
                Map.entry(McpDocumentFileDomain.EXPORT_AS_TEMPLATE, EditorFileCommand.EXPORT_AS_TEMPLATE),
                Map.entry(McpDocumentFileDomain.APPLY_MODELING_TEMPLATE, EditorFileCommand.MODELING_TEMPLATE))) {
            var toolName = spec.getKey();
            var cmd = spec.getValue();
            var f = new Fixture();
            f.command = cmd;
            f.commandId = cmd.id();
            var uiRuns = new java.util.concurrent.atomic.AtomicInteger();
            var onUiThread = new java.util.concurrent.atomic.AtomicBoolean();
            var nativeSawUiThread = new java.util.concurrent.atomic.AtomicBoolean(true);
            var execution = new McpExecutionBridge(new UiScheduler() {
                public Registration runOnUiThread(Runnable work) {
                    uiRuns.incrementAndGet();
                    onUiThread.set(true);
                    try {
                        work.run();
                    } finally {
                        onUiThread.set(false);
                    }
                    return () -> {};
                }

                public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                    throw new AssertionError();
                }
            });
            f.onNative = () -> nativeSawUiThread.set(onUiThread.get());
            var tools = new McpDocumentFileDomain(
                            f.commands,
                            f.grants.domain,
                            execution,
                            () -> {
                                if (f.failState) throw new IllegalStateException("secret");
                                return f.state;
                            },
                            f.documents)
                    .tools();
            assertEquals(
                    McpExecutionAffinity.DIRECT,
                    tools.registration(toolName).affinity(),
                    toolName + " must register with DIRECT affinity");

            boolean isWrite = cmd.mode() == UserFileMode.WRITE;
            var args = new java.util.LinkedHashMap<String, Object>();
            args.put("operationId", "tpl-off-edt-" + cmd.name());
            args.put("grantId", f.grant(cmd.mode(), List.of("cmo3")));
            args.put("expectedState", fstate());
            if (isWrite) {
                args.put("overwritePolicy", "REJECT_EXISTING");
            }
            @SuppressWarnings("unchecked")
            var out = (Map<String, Object>) McpRequestRegistry.inSession(f.session, () -> tools.call(toolName, args))
                    .get("structuredContent");
            assertEquals("EXECUTED", out.get("outcome"), toolName + ": " + out);
            assertFalse(nativeSawUiThread.get(), toolName + " must invoke commands.execute off the UI thread");
            assertEquals(3, uiRuns.get(), toolName + " must run pre-check, second check, and readback on UI thread");

            // STALE_STATE check
            var staleArgs = new java.util.LinkedHashMap<String, Object>(args);
            staleArgs.put("operationId", "tpl-stale-" + cmd.name());
            staleArgs.put("grantId", f.grant(cmd.mode(), List.of("cmo3")));
            var staleState = new java.util.LinkedHashMap<String, Object>(fstate());
            staleState.put("historyRevision", 99L);
            staleArgs.put("expectedState", staleState);
            @SuppressWarnings("unchecked")
            var staleOut =
                    (Map<String, Object>) McpRequestRegistry.inSession(f.session, () -> tools.call(toolName, staleArgs))
                            .get("structuredContent");
            assertEquals("NOT_APPLIED", staleOut.get("outcome"));
            assertEquals("STALE_STATE", staleOut.get("code"));

            // UNAVAILABLE check
            f.available = false;
            var unavailArgs = new java.util.LinkedHashMap<String, Object>(args);
            unavailArgs.put("operationId", "tpl-unavail-" + cmd.name());
            unavailArgs.put("grantId", f.grant(cmd.mode(), List.of("cmo3")));
            @SuppressWarnings("unchecked")
            var unavailOut = (Map<String, Object>)
                    McpRequestRegistry.inSession(f.session, () -> tools.call(toolName, unavailArgs))
                            .get("structuredContent");
            assertEquals("NOT_APPLIED", unavailOut.get("outcome"));
            assertEquals("UNAVAILABLE", unavailOut.get("code"));
            f.available = true;

            // Post-readback failure semantics: EXPORT_AS_TEMPLATE expects unchanged state -> STATE_READBACK_WARNING;
            // MODELING_TEMPLATE mutates the model -> NATIVE_FILE_COMMAND_REPORTED.
            f.onNative = () -> f.failState = true;
            var warnArgs = new java.util.LinkedHashMap<String, Object>(args);
            warnArgs.put("operationId", "tpl-warn-" + cmd.name());
            warnArgs.put("grantId", f.grant(cmd.mode(), List.of("cmo3")));
            @SuppressWarnings("unchecked")
            var warnOut =
                    (Map<String, Object>) McpRequestRegistry.inSession(f.session, () -> tools.call(toolName, warnArgs))
                            .get("structuredContent");
            assertEquals("EXECUTED", warnOut.get("outcome"));
            assertEquals(isWrite ? "STATE_READBACK_WARNING" : "NATIVE_FILE_COMMAND_REPORTED", warnOut.get("code"));
            f.failState = false;
        }
    }

    @Test
    void motionExportAndImportDispatchOffUiThreadWhileValidatingSnapshotOnUiThread() {
        for (boolean isExport : List.of(true, false)) {
            var f = new Fixture();
            f.command = isExport ? EditorFileCommand.EXPORT_MOTION : EditorFileCommand.IMPORT_MOTION;
            f.commandId = f.command.id();
            var toolName = isExport ? McpDocumentFileDomain.EXPORT_MOTION : McpDocumentFileDomain.IMPORT_MOTION;

            var uiRuns = new java.util.concurrent.atomic.AtomicInteger();
            var onUiThread = new java.util.concurrent.atomic.AtomicBoolean();
            var isAvailableOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var executeOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var stateReadbackOnUi = new java.util.concurrent.atomic.AtomicReference<Boolean>();
            var trackingExecution = new McpExecutionBridge(new UiScheduler() {
                @Override
                public Registration runOnUiThread(Runnable work) {
                    uiRuns.incrementAndGet();
                    onUiThread.set(true);
                    try {
                        work.run();
                    } finally {
                        onUiThread.set(false);
                    }
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                    throw new AssertionError();
                }
            });

            f.onAvailable = () -> isAvailableOnUi.set(onUiThread.get());
            f.onNative = () -> executeOnUi.set(onUiThread.get());
            var trackingTools = new McpDocumentFileDomain(
                            f.commands,
                            f.grants.domain,
                            trackingExecution,
                            () -> {
                                stateReadbackOnUi.set(onUiThread.get());
                                return f.state;
                            },
                            f.documents)
                    .tools();

            assertEquals(
                    McpExecutionAffinity.DIRECT,
                    trackingTools.registration(toolName).affinity(),
                    toolName + " must declare DIRECT execution affinity");

            var args = new LinkedHashMap<String, Object>();
            args.put("operationId", isExport ? "exp-motion-off-edt" : "imp-motion-off-edt");
            args.put("grantId", f.grant(isExport ? UserFileMode.WRITE : UserFileMode.READ, List.of("json")));
            args.put("documentSnapshotId", f.snapshotId());
            if (isExport) {
                args.put("overwritePolicy", "REJECT_EXISTING");
            }
            @SuppressWarnings("unchecked")
            var out = (Map<String, Object>)
                    McpRequestRegistry.inSession(f.session, () -> trackingTools.call(toolName, args))
                            .get("structuredContent");

            assertEquals("EXECUTED", out.get("outcome"), out.toString());
            assertEquals(1, f.saves);
            assertEquals(Boolean.TRUE, isAvailableOnUi.get(), toolName + " availability check must run on UI thread");
            assertEquals(Boolean.FALSE, executeOnUi.get(), toolName + " commands.execute must run off UI thread");
            assertEquals(
                    Boolean.TRUE, stateReadbackOnUi.get(), toolName + " post-execute readback must run on UI thread");
            assertEquals(
                    3,
                    uiRuns.get(),
                    toolName + " expected exactly 3 short UI-thread hops (pre-check, re-check, readback)");
        }
    }

    @Test
    void openAndImportPsdUseDirectAffinityDispatchOffUiThreadAndEnforceCapacityOnUiThread() {
        for (String toolName : List.of(McpDocumentFileDomain.OPEN, McpDocumentFileDomain.IMPORT_PSD)) {
            var f = new Fixture();
            f.command = EditorFileCommand.OPEN;
            f.commandId = EditorFileCommand.OPEN.id();
            var uiRuns = new java.util.concurrent.atomic.AtomicInteger();
            var onUiThread = new java.util.concurrent.atomic.AtomicBoolean();
            var nativeSawUiThread = new java.util.concurrent.atomic.AtomicBoolean(true);
            var execution = new McpExecutionBridge(new UiScheduler() {
                public Registration runOnUiThread(Runnable work) {
                    uiRuns.incrementAndGet();
                    onUiThread.set(true);
                    try {
                        work.run();
                    } finally {
                        onUiThread.set(false);
                    }
                    return () -> {};
                }

                public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                    throw new AssertionError();
                }
            });
            f.onNative = () -> nativeSawUiThread.set(onUiThread.get());
            var tools = new McpDocumentFileDomain(f.commands, f.grants.domain, execution, () -> f.state, f.documents)
                    .tools();

            assertEquals(
                    McpExecutionAffinity.DIRECT,
                    tools.registration(toolName).affinity(),
                    toolName + " must register with DIRECT affinity");

            var args = Map.<String, Object>of(
                    "operationId",
                    "off-edt-" + toolName,
                    "grantId",
                    f.grant(UserFileMode.READ, List.of("psd")),
                    "documentSnapshotId",
                    f.snapshotId());
            @SuppressWarnings("unchecked")
            var out = (Map<String, Object>) McpRequestRegistry.inSession(f.session, () -> tools.call(toolName, args))
                    .get("structuredContent");

            assertEquals("EXECUTED", out.get("outcome"), toolName + ": " + out);
            assertFalse(nativeSawUiThread.get(), toolName + " must invoke commands.execute off the UI thread");
            assertEquals(
                    3,
                    uiRuns.get(),
                    toolName + ": pre-check, second state check, and post-readback must still run on UI thread");

            // Document capacity limit (128 docs) must still reject on the UI thread before consuming grant or executing
            var full = new Fixture();
            full.command = EditorFileCommand.OPEN;
            full.commandId = EditorFileCommand.OPEN.id();
            full.inventory.docs.clear();
            for (int i = 0; i < 128; i++) {
                full.inventory.docs.add(McpDocumentLifecycleDomainTest.doc("doc-" + i, "model-" + i));
            }
            full.inventory.active = full.inventory.docs.get(0);
            var capacityArgs = Map.<String, Object>of(
                    "operationId",
                    "capacity-" + toolName,
                    "grantId",
                    full.grant(UserFileMode.READ, List.of("psd")),
                    "documentSnapshotId",
                    full.snapshotId());
            var capacityOut = full.call(toolName, capacityArgs);
            assertEquals("NOT_APPLIED", capacityOut.get("outcome"), toolName + ": " + capacityOut);
            assertEquals("ADMISSION_REJECTED", capacityOut.get("code"), toolName + ": " + capacityOut);
            assertEquals(0, full.saves, toolName + " must not execute native command when at document capacity");
        }
    }

    static Map<String, Object> fstate() {
        return Map.of(
                "documentId",
                "doc",
                "modelId",
                "model",
                "historyGeneration",
                1L,
                "historyRevision",
                2L,
                "historyDocumentBinding",
                "hd",
                "historyManagerBinding",
                "hm");
    }

    static class Fixture {
        final McpFileGrantDomainTest.Fixture grants = new McpFileGrantDomainTest.Fixture();
        String session = "session", commandId = "save.as";
        EditorFileCommand command = EditorFileCommand.SAVE_AS;
        EditorOverwritePolicy expectedOverwritePolicy = EditorOverwritePolicy.REJECT_EXISTING;
        Runnable onAvailable = () -> {};
        final McpDocumentLifecycleDomainTest.Fixture inventory = new McpDocumentLifecycleDomainTest.Fixture();
        final McpDocumentLifecycleDomain documents = new McpDocumentLifecycleDomain(
                inventory.facade, inventory.service, inventory.execution, inventory::binding, () -> inventory.now);
        final McpToolCatalog documentTools = documents.tools();
        Map<String, Object> state = fstate();
        boolean available = true, throwNative, cancelUi, failState;
        int saves, directSaves, reads, changeAtRead, grantCount;
        Runnable onNative = () -> {};
        Runnable beforeUi = () -> {};
        EditorCommandResult.Status status = EditorCommandResult.Status.EXECUTED;
        EditorFileCommandRequest lastRequest;
        EditorParameterizedRequest lastParameterizedRequest;
        McpFileGrantDomainTest.Handle handle;
        final EditorCommandService commands = (EditorCommandService) Proxy.newProxyInstance(
                EditorCommandService.class.getClassLoader(), new Class<?>[] {EditorCommandService.class}, (p, m, a) -> {
                    if (m.getName().equals("isAvailable")) {
                        onAvailable.run();
                        return available;
                    }
                    if (m.getName().equals("available")) {
                        return available ? Set.of(EditorCommand.SAVE) : Set.of();
                    }
                    if (m.getName().equals("execute") && a[0] == EditorCommand.SAVE) {
                        directSaves++;
                        onNative.run();
                        if (throwNative) throw new IllegalStateException("secret path");
                        return new EditorCommandResult(status, commandId);
                    }
                    if (m.getName().equals("execute") && a[0] instanceof EditorParameterizedRequest paramRequest) {
                        lastParameterizedRequest = paramRequest;
                        saves++;
                        onNative.run();
                        if (throwNative) throw new IllegalStateException("secret path");
                        return new EditorCommandResult(status, commandId);
                    }
                    if (!m.getName().equals("execute") || !(a[0] instanceof EditorFileCommandRequest request))
                        throw new AssertionError(m.getName());
                    assertEquals(command, request.command());
                    assertEquals(command.mode(), request.file().mode());
                    assertEquals(expectedOverwritePolicy, request.overwritePolicy());
                    lastRequest = request;
                    saves++;
                    onNative.run();
                    if (throwNative) throw new IllegalStateException("secret path");
                    return new EditorCommandResult(status, commandId);
                });
        final McpExecutionBridge execution = new McpExecutionBridge(new UiScheduler() {
            public Registration runOnUiThread(Runnable work) {
                if (cancelUi) throw new CancellationException();
                beforeUi.run();
                work.run();
                return () -> {};
            }

            public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                throw new AssertionError();
            }
        });
        dev.turboism.sdk.cubism.model.PartPackageService partPackages =
                new dev.turboism.sdk.cubism.model.PartPackageService() {
                    @Override
                    public dev.turboism.sdk.cubism.model.PartPackageSummary inspect(
                            dev.turboism.sdk.ui.UserFileHandle readGrant) {
                        return new dev.turboism.sdk.cubism.model.PartPackageSummary(
                                50300L,
                                50305,
                                true,
                                4,
                                1,
                                1,
                                1,
                                1,
                                0,
                                1,
                                0,
                                List.of(new dev.turboism.sdk.cubism.model.PartId("PartHead")),
                                List.of("ParamAngleX"));
                    }

                    @Override
                    public EditorCommandResult exportParts(
                            dev.turboism.sdk.ui.UserFileHandle writeGrant,
                            EditorOverwritePolicy overwritePolicy,
                            EditorModelPartPackageExportOptions options) {
                        return commands.execute(new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                                writeGrant,
                                overwritePolicy,
                                Optional.of(options)));
                    }

                    @Override
                    public EditorCommandResult importParts(
                            dev.turboism.sdk.ui.UserFileHandle readGrant, EditorModelPartPackageImportOptions options) {
                        return commands.execute(new EditorFileCommandRequest(
                                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                                readGrant,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(options)));
                    }
                };
        final McpToolCatalog tools = new McpDocumentFileDomain(
                        commands,
                        grants.domain,
                        execution,
                        () -> {
                            reads++;
                            if (changeAtRead > 0 && reads >= changeAtRead) {
                                if (failState) throw new IllegalStateException("secret");
                                state = new LinkedHashMap<>(state);
                                state.put("historyRevision", 9L);
                            }
                            return state;
                        },
                        documents,
                        () -> partPackages)
                .tools();

        public String grant(UserFileMode mode) {
            return grant(mode, List.of("cmo3"));
        }

        public String grant(UserFileMode mode, List<String> extensions) {
            return grant(mode, extensions, false);
        }

        String grantBundle(List<String> extensions) {
            return grant(UserFileMode.WRITE, extensions, true);
        }

        public String grant(UserFileMode mode, List<String> extensions, boolean bundleScoped) {
            var args = new LinkedHashMap<>(grants.args("grant" + grantCount++));
            args.put("mode", mode.name());
            args.put("allowedExtensions", extensions);
            if (bundleScoped) args.put("bundleScoped", true);
            var output = grants.call(McpFileGrantDomain.REQUEST, args);
            assertEquals("PENDING", output.get("state"));
            handle = new McpFileGrantDomainTest.Handle();
            handle.mode = mode;
            handle.bundleGrant = bundleScoped;
            grants.grant(handle);
            return (String) grants.status((String) args.get("operationId")).get("grantId");
        }

        String snapshotId() {
            var read = McpRequestRegistry.inSession(session, () -> (Map<?, ?>) documentTools
                    .call(McpDocumentLifecycleDomain.READ, Map.of())
                    .get("structuredContent"));
            return (String) read.get("snapshotId");
        }

        Map<String, Object> openRequest(String op, String grant) {
            command = EditorFileCommand.OPEN;
            commandId = "open";
            var read = McpRequestRegistry.inSession(session, () -> (Map<?, ?>) documentTools
                    .call(McpDocumentLifecycleDomain.READ, Map.of())
                    .get("structuredContent"));
            return Map.of("operationId", op, "grantId", grant, "documentSnapshotId", read.get("snapshotId"));
        }

        Map<String, Object> request(String op, String grant) {
            return Map.of(
                    "operationId",
                    op,
                    "grantId",
                    grant,
                    "overwritePolicy",
                    "REJECT_EXISTING",
                    "expectedState",
                    new LinkedHashMap<>(state));
        }

        Map<String, Object> save(Map<String, Object> args) {
            return call(McpDocumentFileDomain.SAVE_AS, args);
        }

        Map<String, Object> result(String op) {
            return call(McpDocumentFileDomain.RESULT, Map.of("operationId", op));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) McpRequestRegistry.inSession(session, () -> tools.call(name, args))
                    .get("structuredContent");
        }
    }
}
