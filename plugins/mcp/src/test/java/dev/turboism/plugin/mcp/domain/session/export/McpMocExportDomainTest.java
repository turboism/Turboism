package dev.turboism.plugin.mcp.domain.session.export;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageBindingDomainTest;
import dev.turboism.plugin.mcp.domain.session.document.McpFileInspectDomainTest;
import dev.turboism.plugin.mcp.support.McpMocPackage;
import dev.turboism.plugin.mcp.support.McpMocPackageTest;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.core.*;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.ui.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.junit.jupiter.api.Test;

class McpMocExportDomainTest {
    @Test
    void nativeExportInspectionAndAuthorizedAtomicPackageHaveExactEvidenceAndNoHostReplay() throws Exception {
        var f = new Fixture();
        var request = f.plan("export");
        assertEquals(0, f.exports);
        assertEquals(0, f.inspections);
        assertEquals(0, f.writes);
        assertEquals(0, f.handle.closes);
        assertEquals("QUEUED", f.start(request).get("phase"));
        f.worker.runNext();
        assertEquals("WRITING", f.result("export").get("phase"));
        assertEquals(0, f.handle.closes);
        assertEquals(1, f.exports);
        assertEquals(1, f.inspections);
        assertEquals(1, f.writes);
        var zip = McpMocPackageTest.unzip(f.written);
        assertTrue(zip.containsKey("model.model3.json"));
        f.complete(true);
        var result = f.result("export");
        assertEquals("WRITTEN", result.get("outcome"), result.toString());
        assertEquals(true, result.get("fileWriteConfirmed"));
        assertEquals(false, result.get("fileReadbackVerified"));
        assertEquals(false, result.get("fullCharacterDelivery"));
        assertEquals(McpMocPackage.hash(f.written), result.get("archiveSha256"));
        assertEquals(f.written.length, result.get("archiveBytes"));
        assertEquals(1, f.handle.closes);
        f.forbidHost = true;
        assertEquals(result, f.result("export"));
        assertEquals(result, f.start(request));
        assertEquals(1, f.exports);
        var conflict = new LinkedHashMap<>(request);
        conflict.put("grantId", "different");
        assertEquals("OPERATION_ID_CONFLICT", f.start(conflict).get("error"));
        assertFalse(result.toString().contains("secret"));
        assertFalse(result.containsKey("bytes"));
    }

    @Test
    void sourceHistoryIdentityAtlasMetadataAndTtlAreCheckedBeforeExport() {
        for (String kind :
                List.of("revision", "generation", "document", "model", "manager", "atlas", "ttl", "session")) {
            var f = new Fixture();
            var request = f.plan(kind);
            switch (kind) {
                case "revision" -> f.base.revision++;
                case "generation" -> f.base.generation++;
                case "document" -> f.base.document = "other";
                case "model" -> f.base.modelId = "other";
                case "manager" -> f.base.manager = "other";
                case "atlas" -> f.atlasName = "changed";
                case "ttl" -> f.now = McpAtlasDomain.TTL;
                case "session" -> f.session = "foreign";
            }
            f.start(request);
            f.worker.runNext();
            assertEquals("NOT_WRITTEN", f.result(kind).get("outcome"), kind);
            assertEquals(0, f.exports);
            assertEquals(0, f.writes);
            assertEquals(0, f.handle.closes);
        }
    }

    @Test
    void emptyAtlasUnavailableCoreAndSourcePixelBudgetRejectPurePlan() {
        for (String kind : List.of("empty", "core", "inspection", "pixels")) {
            var f = new Fixture();
            if (kind.equals("empty")) f.empty = true;
            if (kind.equals("core")) f.coreAvailable = false;
            if (kind.equals("inspection")) f.inspectAvailable = false;
            var args = f.args("plan", f.grant("WRITE", List.of("zip")));
            if (kind.equals("pixels"))
                args.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 4096, "maxTotalPixels", 1));
            assertEquals(false, f.call(McpMocExportDomain.PLAN, args).get("ok"), kind);
            assertEquals(0, f.exports);
            assertEquals(0, f.inspections);
            assertEquals(0, f.writes);
        }
    }

    @Test
    void invalidNativeSettingsTextureIndicesMocAndPostExportStateNeverWrite() {
        for (String kind : List.of(
                "settings",
                "dimensions",
                "textureCount",
                "mocBudget",
                "coreVersion",
                "inconsistent",
                "unknown",
                "state",
                "throw",
                "coreThrow")) {
            var f = new Fixture();
            Map<String, Object> request;
            if (kind.equals("coreVersion")) {
                var targetSettings = new CubismMocExportSettings(
                        0,
                        0,
                        100,
                        false,
                        false,
                        false,
                        false,
                        true,
                        false,
                        Optional.of(CubismMocFormat.V5_03_00),
                        true,
                        false);
                f.export = new CubismMocExport(
                        McpMocPackageTest.moc(),
                        f.export.textures(),
                        targetSettings,
                        Optional.empty(),
                        Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                        Optional.empty());
                var planArgs = f.args(kind, f.grant("WRITE", List.of("zip")));
                planArgs.put("settings", McpMocPackage.project(targetSettings));
                var planned = f.call(McpMocExportDomain.PLAN, planArgs);
                assertEquals(true, planned.get("ok"), planned.toString());
                request = new LinkedHashMap<>(map(planned.get("executeRequest")));
            } else {
                request = f.plan(kind);
            }
            switch (kind) {
                case "settings" ->
                    f.export = new CubismMocExport(
                            McpMocPackageTest.moc(),
                            f.export.textures(),
                            new CubismMocExportSettings(
                                    1, 0, 100, false, false, false, false, true, false, Optional.empty(), true, false),
                            Optional.empty(),
                            Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                            Optional.empty());
                case "dimensions" ->
                    f.export = new CubismMocExport(
                            McpMocPackageTest.moc(),
                            List.of(
                                    new CubismExportTexture(2, 2, new int[4]),
                                    f.export.textures().get(1)),
                            McpMocPackageTest.SETTINGS,
                            Optional.empty(),
                            Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                            Optional.empty());
                case "textureCount" ->
                    f.export = new CubismMocExport(
                            McpMocPackageTest.moc(),
                            List.of(f.export.textures().get(0)),
                            McpMocPackageTest.SETTINGS,
                            Optional.empty(),
                            Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                            Optional.empty());
                case "mocBudget" -> {
                    var bytes = new byte[1025];
                    System.arraycopy(McpMocPackageTest.moc(), 0, bytes, 0, 64);
                    f.export = new CubismMocExport(
                            bytes,
                            f.export.textures(),
                            McpMocPackageTest.SETTINGS,
                            Optional.empty(),
                            Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                            Optional.empty());
                }
                case "coreVersion" -> f.info = new MocInfo(MocVersion.V5_0, MocConsistency.CONSISTENT);
                case "inconsistent" -> f.info = new MocInfo(MocVersion.V5_3, MocConsistency.INCONSISTENT);
                case "unknown" -> f.info = new MocInfo(MocVersion.UNKNOWN, MocConsistency.UNKNOWN);
                case "state" -> f.afterExport = () -> f.base.revision++;
                case "throw" ->
                    f.afterExport = () -> {
                        throw new IllegalStateException("secret");
                    };
                case "coreThrow" -> f.throwInspect = true;
            }
            f.start(request);
            f.worker.runNext();
            var result = f.result(kind);
            assertEquals("NOT_WRITTEN", result.get("outcome"), kind + result);
            if (Set.of("coreVersion", "inconsistent", "unknown").contains(kind)) {
                assertEquals("MOC_VALIDATION_FAILED", result.get("code"), kind + result);
            }
            assertEquals(0, f.writes);
            assertEquals(0, f.handle.closes);
            assertFalse(result.toString().contains("secret"));
        }
    }

    @Test
    void deniedWrongModeForeignExpiredRevokedOrWrongExtensionGrantsCannotWrite() {
        for (String kind : List.of("missing", "read", "extensions", "expired", "revoked")) {
            var f = new Fixture();
            var grant = kind.equals("missing")
                    ? "missing"
                    : f.grant(
                            kind.equals("read") ? "READ" : "WRITE",
                            kind.equals("extensions") ? List.of("zip", "png") : List.of("zip"));
            var planned = f.call(McpMocExportDomain.PLAN, f.args(kind, grant));
            var request = new LinkedHashMap<>(map(planned.get("executeRequest")));
            if (kind.equals("expired")) f.grants.now = f.grants.now.plus(McpFileGrantDomain.TTL);
            if (kind.equals("revoked")) f.handle.revoke();
            f.start(request);
            f.worker.runNext();
            assertEquals("NOT_WRITTEN", f.result(kind).get("outcome"), kind);
            assertEquals(0, f.writes);
        }
    }

    @Test
    void pendingWriteKeepsLeaseAndGlobalSlotAndRecordsActualCompletionAfterSessionDropOrClose() {
        for (String kind : List.of("session", "close")) {
            var f = new Fixture();
            var request = f.plan(kind);
            f.start(request);
            f.worker.runNext();
            var stage = f.write;
            if (kind.equals("session")) f.domain.dropSession("session");
            else f.domain.close();
            assertFalse(stage.isCancelled());
            assertEquals(0, f.handle.closes);
            f.complete(true);
            assertEquals(1, f.handle.closes);
            assertEquals(1, f.writes);
            assertEquals(
                    kind.equals("close") ? "UNAVAILABLE" : "NOT_FOUND",
                    f.result(kind).get("error"));
        }
    }

    @Test
    void olderSdkMissingBoundedWriteFailsClosedAndClosesLeaseWithoutRetry() {
        var f = new Fixture();
        var request = f.plan("old-sdk");
        f.missingApi = true;
        f.start(request);
        f.worker.runNext();
        var result = f.result("old-sdk");
        assertEquals("NOT_WRITTEN", result.get("outcome"));
        assertEquals("BOUNDED_WRITE_API_UNAVAILABLE", result.get("code"));
        assertEquals(1, f.handle.closes);
        f.forbidHost = true;
        assertEquals(result, f.start(request));
    }

    @Test
    void writeFalseIsKnownUnchangedWhileExceptionalNullAndSubmissionLossAreUnknown() {
        for (String kind : List.of("false", "exception", "null", "throw", "nullStage")) {
            var f = new Fixture();
            var request = f.plan(kind);
            f.throwWrite = kind.equals("throw");
            f.nullStage = kind.equals("nullStage");
            f.start(request);
            f.worker.runNext();
            if (kind.equals("false")) f.complete(false);
            if (kind.equals("exception")) f.write.completeExceptionally(new IllegalStateException("secret"));
            if (kind.equals("null")) f.write.complete(null);
            var result = f.result(kind);
            assertEquals(
                    kind.equals("false") ? "NOT_WRITTEN" : "OUTCOME_UNKNOWN", result.get("outcome"), result.toString());
            assertEquals(1, f.handle.closes);
            f.forbidHost = true;
            assertEquals(result, f.start(request));
            assertEquals(1, f.writes);
            assertFalse(result.toString().contains("secret"));
        }
    }

    @Test
    void shutdownBeforeQueuedWorkAndWorkerRejectionDoNotExportOrConsumeGrant() {
        for (boolean rejected : List.of(false, true)) {
            var f = new Fixture();
            var request = f.plan("stop");
            f.worker.reject = rejected;
            f.start(request);
            if (!rejected) {
                f.domain.close();
                f.worker.runNext();
            }
            assertEquals(0, f.exports);
            assertEquals(0, f.writes);
            assertEquals(0, f.handle.closes);
        }
    }

    @Test
    void snapshotRequestCannotChangeGrantPolicyAndResultRetentionDoesNotEvict() {
        var f = new Fixture();
        var request = f.plan("mismatch");
        request.put("grantId", "different");
        f.start(request);
        f.worker.runNext();
        assertEquals("INVALID_ARGUMENT", f.result("mismatch").get("code"));
        assertEquals(0, f.exports);
        f.worker.reject = true;
        for (int i = 0; i < 127; i++) {
            var args = new LinkedHashMap<>(request);
            args.put("operationId", "reject" + i);
            assertEquals("NOT_WRITTEN", f.start(args).get("outcome"));
        }
        request.put("operationId", "full");
        assertEquals("RESULT_STORE_FULL", f.start(request).get("error"));
        assertEquals("NOT_WRITTEN", f.result("mismatch").get("outcome"));
    }

    @Test
    void encodingBudgetAndFinalWriteHistoryExpiryAreCheckedBeforeGrantConsumption() {
        for (String kind : List.of("budget", "revision", "ttl", "session", "close")) {
            var f = new Fixture();
            var args = f.args(kind, f.grant("WRITE", List.of("zip")));
            if (kind.equals("budget"))
                args.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 100, "maxTotalPixels", 4));
            var planned = f.call(McpMocExportDomain.PLAN, args);
            assertEquals(true, planned.get("ok"));
            var request = new LinkedHashMap<>(map(planned.get("executeRequest")));
            if (kind.equals("ttl")) f.afterExport = () -> f.now = McpAtlasDomain.TTL;
            var observations = new java.util.concurrent.atomic.AtomicInteger();
            f.onSource = () -> {
                if (f.exports > 0 && observations.incrementAndGet() == 2)
                    switch (kind) {
                        case "revision" -> f.base.revision++;
                        case "session" -> f.domain.dropSession("session");
                        case "close" -> f.domain.close();
                    }
            };
            f.start(request);
            f.worker.runNext();
            assertEquals(1, f.exports, kind);
            assertEquals(0, f.writes, kind);
            assertEquals(0, f.handle.closes, kind);
            if (!Set.of("session", "close").contains(kind))
                assertEquals("NOT_WRITTEN", f.result(kind).get("outcome"), kind + f.result(kind));
        }
    }

    @Test
    void retainedPlansExpireOrEvictWithoutExportAndAreBoundToMcpSession() {
        var f = new Fixture();
        var request = f.plan("old");
        for (int i = 0; i < 16; i++) f.plan("fresh" + i);
        f.start(request);
        f.worker.runNext();
        assertEquals("NOT_FOUND", f.result("old").get("code"));
        assertEquals(0, f.exports);
        f.session = "";
        assertEquals("SESSION_REQUIRED", f.start(request).get("error"));
    }

    @Test
    void schemasRejectPathsInlineBytesBadSettingsBudgetsAndOverwritePolicy() {
        var f = new Fixture();
        var request = f.plan("schema");
        for (String key : List.of("path", "base64", "settings", "expectedState")) {
            var bad = new LinkedHashMap<>(request);
            bad.put(key, "forbidden");
            assertThrows(IllegalArgumentException.class, () -> f.start(bad));
        }
        var policy = f.args("invalid", "unused");
        policy.put("writePolicy", "REJECT_EXISTING");
        assertThrows(IllegalArgumentException.class, () -> f.call(McpMocExportDomain.PLAN, policy));
        var args = f.args("invalid", "unused");
        args.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 134217729, "maxTotalPixels", 4));
        var bad = args;
        assertThrows(IllegalArgumentException.class, () -> f.call(McpMocExportDomain.PLAN, bad));
        assertEquals(0, f.exports);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> body.apply(m.getName(), a));
    }

    static class Fixture {
        final McpImageBindingDomainTest.Fixture base = new McpImageBindingDomainTest.Fixture();
        final McpFileGrantDomainTest.Fixture grants = new McpFileGrantDomainTest.Fixture();
        final McpFileInspectDomainTest.Worker worker = new McpFileInspectDomainTest.Worker();
        String session = "session", atlasName = "atlas";
        long now;
        int exports, inspections, writes, grantCount;
        boolean forbidHost,
                empty,
                coreAvailable = true,
                inspectAvailable = true,
                throwInspect,
                throwWrite,
                nullStage,
                missingApi;
        Runnable afterExport = () -> {}, onSource = () -> {};
        CubismMocExport export = McpMocPackageTest.export();
        MocInfo info = new MocInfo(MocVersion.V5_3, MocConsistency.CONSISTENT);
        byte[] written;
        CompletableFuture<UserFileWriteResult> write;
        McpFileGrantDomainTest.Handle handle;
        final ModelTextures textures = proxy(ModelTextures.class, (name, args) -> {
            check();
            assertEquals("textureAtlases", name);
            onSource.run();
            if (empty) return List.of();
            return java.util.stream.IntStream.range(0, 2)
                    .mapToObj(index -> new AtlasTexture() {
                        public TextureAtlasId id() {
                            return new TextureAtlasId("atlas" + index);
                        }

                        public String name() {
                            return atlasName + index;
                        }

                        public int width() {
                            return index == 0 ? 2 : 1;
                        }

                        public int height() {
                            return index == 0 ? 1 : 2;
                        }

                        public int atlasVersion() {
                            return 1;
                        }

                        public int modelImageCount() {
                            return 1;
                        }
                    })
                    .toList();
        });
        final List<Parameter> modelParameters = new ArrayList<>();
        final List<Drawable> modelDrawables = new ArrayList<>();
        final List<Deformer> modelDeformers = new ArrayList<>();
        final List<Part> modelParts = new ArrayList<>();
        final List<Alias> modelAliases = new ArrayList<>();
        final List<ArtPath> modelArtPaths = new ArrayList<>();
        final Parameters paramsProxy = proxy(Parameters.class, (name, args) -> List.copyOf(modelParameters));
        final Drawables drawablesProxy = proxy(Drawables.class, (name, args) -> List.copyOf(modelDrawables));
        final Deformers deformersProxy = proxy(Deformers.class, (name, args) -> List.copyOf(modelDeformers));
        final Parts partsProxy = proxy(Parts.class, (name, args) -> List.copyOf(modelParts));
        final Glues gluesProxy = proxy(Glues.class, (name, args) -> List.of());
        final Aliases aliasesProxy = proxy(Aliases.class, (name, args) -> List.copyOf(modelAliases));
        final ArtPaths artPathsProxy = proxy(ArtPaths.class, (name, args) -> List.copyOf(modelArtPaths));
        final CubismModel model = proxy(CubismModel.class, (name, args) -> {
            check();
            if (name.equals("textures")) return textures;
            if (name.equals("openReadScope")) return (CubismModel.ReadScope) () -> {};
            if (name.equals("targetVersion")) return Optional.of(ModelTargetVersion.CUBISM_5_3);
            if (name.equals("parameters")) return paramsProxy;
            if (name.equals("drawables")) return drawablesProxy;
            if (name.equals("deformers")) return deformersProxy;
            if (name.equals("parts")) return partsProxy;
            if (name.equals("glues")) return gluesProxy;
            if (name.equals("aliases")) return aliasesProxy;
            if (name.equals("artPaths")) return artPathsProxy;
            if (name.equals("exportMoc")) {
                exports++;
                afterExport.run();
                return export;
            }
            if (name.equals("exportExpressionJson")) {
                return "{\"Type\":\"Live2D Expression\",\"FadeInTime\":" + args[0] + ",\"FadeOutTime\":" + args[1]
                        + ",\"Parameters\":[]}";
            }
            if (name.equals("exportPoseJson")) {
                return "{\"Type\":\"Live2D Pose\",\"FadeInTime\":" + args[0] + ",\"Groups\":[]}";
            }
            throw new AssertionError(name);
        });
        final CoreRuntimeInfo core = new CoreRuntimeInfo() {
            public boolean isAvailable() {
                check();
                return coreAvailable;
            }

            public CoreVersion version() {
                throw new AssertionError();
            }

            public CoreCapabilities capabilities() {
                check();
                return new CoreCapabilities(false, false, inspectAvailable);
            }

            public MocInspector mocInspector() {
                return new MocInspector() {
                    public MocVersion latestVersion() {
                        throw new AssertionError();
                    }

                    public MocInfo inspect(MocData data) {
                        check();
                        inspections++;
                        assertArrayEquals(export.moc3(), data.toByteArray());
                        if (throwInspect) throw new IllegalStateException("secret");
                        return info;
                    }
                };
            }
        };
        dev.turboism.sdk.cubism.physics.PhysicsSimulatorService physicsSimulator =
                dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
        Optional<java.nio.file.Path> documentFilePath = Optional.empty();
        final CubismFacade facade = proxy(CubismFacade.class, (name, args) -> {
            check();
            if (name.equals("coreRuntime")) return core;
            if (name.equals("physicsSimulator")) return physicsSimulator;
            if (name.equals("activeModelDocument"))
                return Optional.of(new dev.turboism.sdk.cubism.DocumentSnapshot(
                        "doc", "doc", "doc", documentFilePath, Optional.empty()));
            throw new AssertionError(name);
        });
        final UserFileAccessService files = proxy(UserFileAccessService.class, (name, args) -> {
            assertEquals("writeBytesAtomicBounded", name);
            if (missingApi) throw new NoSuchMethodError("older-sdk");
            writes++;
            assertSame(handle, args[0]);
            written = ((byte[]) args[1]).clone();
            assertTrue(written.length <= ((Number) args[2]).intValue());
            if (throwWrite) throw new IllegalStateException("secret");
            if (nullStage) return null;
            write = new CompletableFuture<>();
            return write;
        });
        final McpMocExportDomain domain = new McpMocExportDomain(
                facade,
                files,
                grants.domain,
                base.execution,
                () -> {
                    check();
                    return new McpStoredAuthoringDomain.Context(model, base.binding());
                },
                () -> now,
                worker);
        final McpToolCatalog tools = domain.tools();

        void check() {
            if (forbidHost) throw new AssertionError("No host access during replay/result");
        }

        public String grant(String mode, List<String> extensions) {
            String id = "grant" + grantCount++;
            var args = new LinkedHashMap<>(grants.args(id));
            args.put("mode", mode);
            args.put("allowedExtensions", extensions);
            grants.call(McpFileGrantDomain.REQUEST, args);
            handle = new McpFileGrantDomainTest.Handle();
            handle.mode = UserFileMode.valueOf(mode);
            grants.grant(handle);
            return (String) grants.status(id).get("grantId");
        }

        public Map<String, Object> args(String op, String grant) {
            return new LinkedHashMap<>(Map.of(
                    "documentId",
                    "doc",
                    "modelId",
                    "model",
                    "operationId",
                    op,
                    "grantId",
                    grant,
                    "writePolicy",
                    "REPLACE_AUTHORIZED_FILE",
                    "settings",
                    McpMocPackage.project(McpMocPackageTest.SETTINGS),
                    "budgets",
                    Map.of("maxMocBytes", 1024, "maxArchiveBytes", 4096, "maxTotalPixels", 4)));
        }

        Map<String, Object> plan(String op) {
            var result = call(McpMocExportDomain.PLAN, args(op, grant("WRITE", List.of("zip"))));
            assertEquals(true, result.get("ok"), result.toString());
            return new LinkedHashMap<>(map(result.get("executeRequest")));
        }

        Map<String, Object> start(Map<String, Object> request) {
            return call(McpMocExportDomain.EXECUTE, request);
        }

        Map<String, Object> result(String op) {
            return call(McpMocExportDomain.RESULT, Map.of("operationId", op));
        }

        Map<String, Object> cancel(String op) {
            return call(McpMocExportDomain.CANCEL, Map.of("operationId", op));
        }

        Map<String, Object> call(String name, Map<String, Object> args) {
            return map(McpRequestRegistry.inSession(session, () -> tools.call(name, args))
                    .get("structuredContent"));
        }

        void complete(boolean success) {
            write.complete(new UserFileWriteResult(
                    success,
                    success
                            ? Optional.empty()
                            : Optional.of(new UserFileError(UserFileErrorCode.IO_FAILURE, "secret"))));
        }
    }

    @Test
    void exportBundlesPhysicsJsonWhenRequestedAndFailsClosedWhenUnavailable() throws Exception {
        // Explicit includePhysicsFps requires PhysicsSimulatorService and fails closed when unavailable.
        var unavailable = new Fixture();
        var unavailableArgs = unavailable.args("no-physics-fps", unavailable.grant("WRITE", List.of("zip")));
        unavailableArgs.put("includePhysics", true);
        unavailableArgs.put("includePhysicsFps", true);
        assertEquals(
                false,
                unavailable.call(McpMocExportDomain.PLAN, unavailableArgs).get("ok"));

        // Default includePhysics (without includePhysicsFps) uses native includePhysicsJson without requiring
        // simulator.
        var nativePhysics = new Fixture();
        var nativePhysicsSettings = new CubismMocExportSettings(
                0, 0, 100, false, false, false, false, true, false, Optional.empty(), true, true, false, false, false);
        nativePhysics.export = new CubismMocExport(
                McpMocPackageTest.moc(),
                McpMocPackageTest.export().textures(),
                nativePhysicsSettings,
                Optional.empty(),
                Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                Optional.of("{\"Version\":3,\"PhysicsSettings\":[]}"),
                Optional.empty());
        var nativePlanArgs = nativePhysics.args("native-physics", nativePhysics.grant("WRITE", List.of("zip")));
        nativePlanArgs.put("includePhysics", true);
        var nativePlan = nativePhysics.call(McpMocExportDomain.PLAN, nativePlanArgs);
        assertEquals(true, nativePlan.get("ok"), nativePlan.toString());
        nativePhysics.start(new LinkedHashMap<>(map(nativePlan.get("executeRequest"))));
        nativePhysics.worker.runNext();
        nativePhysics.complete(true);
        var nativeResult = nativePhysics.result("native-physics");
        assertEquals("WRITTEN", nativeResult.get("outcome"), nativeResult.toString());
        var nativeZip = McpMocPackageTest.unzip(nativePhysics.written);
        assertTrue(nativeZip.containsKey("model.physics3.json"));
        assertTrue(nativeZip.containsKey("model.model3.json"));

        // Explicit includePhysicsFps falls back to PhysicsSimulatorService.exportPhysicsJson.
        var f = new Fixture();
        f.physicsSimulator = proxy(dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.class, (name, args) -> {
            assertEquals("exportPhysicsJson", name);
            return new dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PhysicsJsonExportResult(
                    true, "{\"Version\":3,\"PhysicsSettings\":[]}", List.of());
        });
        var planArgs = f.args("with-physics", f.grant("WRITE", List.of("zip")));
        planArgs.put("includePhysics", true);
        planArgs.put("includePhysicsFps", true);
        var plan = f.call(McpMocExportDomain.PLAN, planArgs);
        assertEquals(true, plan.get("ok"), plan.toString());
        f.start(new LinkedHashMap<>(map(plan.get("executeRequest"))));
        f.worker.runNext();
        f.complete(true);
        var result = f.result("with-physics");
        assertEquals("WRITTEN", result.get("outcome"), result.toString());
        var zip = McpMocPackageTest.unzip(f.written);
        assertTrue(zip.containsKey("model.physics3.json"));
        assertTrue(zip.containsKey("model.model3.json"));
    }

    @Test
    void exportBundlesUserDataHitAreasExpressionsAndPoseWithZipParity() throws Exception {
        var f = new Fixture();
        var fullSettings = new CubismMocExportSettings(
                0, 0, 100, false, false, false, false, true, true, Optional.empty(), true, true, false, true, true);
        var nativeModelWithHitAreas = """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "model.moc3",
                    "Textures": ["textures/texture_00.png", "textures/texture_01.png"],
                    "UserData": "model.userdata3.json"
                  },
                  "Groups": [],
                  "HitAreas": [{"Id": "HitAreaHead", "Name": "Head"}]
                }
                """;
        f.export = new CubismMocExport(
                McpMocPackageTest.moc(),
                McpMocPackageTest.export().textures(),
                fullSettings,
                Optional.of("{\"Version\":3,\"Parameters\":[]}"),
                Optional.of(nativeModelWithHitAreas),
                Optional.of("{\"Version\":3,\"PhysicsSettings\":[]}"),
                Optional.empty(),
                Optional.of(
                        "{\"Version\":3,\"UserData\":[{\"Target\":\"ArtMesh\",\"Id\":\"Mesh1\",\"Value\":\"tag\"}]}"));
        var planArgs = f.args("full-bundle", f.grant("WRITE", List.of("zip")));
        var settingsMap = new LinkedHashMap<>(map(planArgs.get("settings")));
        settingsMap.put("includeArtMeshDisplayInfo", true);
        planArgs.put("settings", settingsMap);
        planArgs.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 16384, "maxTotalPixels", 4));
        planArgs.put("includePhysics", true);
        planArgs.put("includeUserData", true);
        planArgs.put("includeHitAreas", true);
        planArgs.put("includePose", true);
        planArgs.put("poseFadeInTime", 0.4);
        planArgs.put("poseGroups", List.of(List.of(Map.of("id", "PartArmA", "link", List.of("PartSleeveA")))));
        planArgs.put(
                "expressions",
                List.of(Map.of(
                        "name",
                        "Smile",
                        "fadeInTime",
                        0.3,
                        "fadeOutTime",
                        0.6,
                        "parameters",
                        List.of(Map.of("id", "ParamSmile", "value", 1.0, "blend", "Add")))));

        var plan = f.call(McpMocExportDomain.PLAN, planArgs);
        assertEquals(true, plan.get("ok"), plan.toString());
        f.start(new LinkedHashMap<>(map(plan.get("executeRequest"))));
        f.worker.runNext();
        f.complete(true);
        var result = f.result("full-bundle");
        assertEquals("WRITTEN", result.get("outcome"), result.toString());

        var zip = McpMocPackageTest.unzip(f.written);
        assertTrue(zip.containsKey("model.cdi3.json"));
        assertTrue(zip.containsKey("model.physics3.json"));
        assertTrue(zip.containsKey("model.userdata3.json"));
        assertTrue(zip.containsKey("model.pose3.json"));
        assertTrue(zip.containsKey("expressions/Smile.exp3.json"));
        var model = dev.turboism.sdk.json.Json.parseObject(zip.get("model.model3.json"));
        var refs = (Map<?, ?>) model.get("FileReferences");
        assertEquals("model.userdata3.json", refs.get("UserData"));
        assertEquals("model.physics3.json", refs.get("Physics"));
        assertEquals("model.pose3.json", refs.get("Pose"));
        assertEquals(List.of(Map.of("Name", "Smile", "File", "expressions/Smile.exp3.json")), refs.get("Expressions"));
        assertEquals(List.of(Map.of("Id", "HitAreaHead", "Name", "Head")), model.get("HitAreas"));
    }

    @Test
    void toolsAdvertiseCubism5000Through5305() {
        var f = new Fixture();
        var expected = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        assertEquals(
                expected,
                f.tools.registration(McpMocExportDomain.PLAN).versionSupport().supportedVersions());
        assertEquals(
                expected,
                f.tools
                        .registration(McpMocExportDomain.EXECUTE)
                        .versionSupport()
                        .supportedVersions());
    }

    @Test
    void planAcceptsValidTargetFormatsAndRejectsInvalidEnumValues() {
        var f = new Fixture();
        for (CubismMocFormat format : CubismMocFormat.values()) {
            var args = f.args("plan-" + format.name(), f.grant("WRITE", List.of("zip")));
            var settings = new LinkedHashMap<>(map(args.get("settings")));
            settings.put("targetFormat", format.name());
            args.put("settings", settings);
            var planned = f.call(McpMocExportDomain.PLAN, args);
            assertEquals(true, planned.get("ok"), planned.toString());
            assertEquals(format.name(), map(planned.get("settings")).get("targetFormat"));
        }
        var invalidArgs = f.args("invalid-format", f.grant("WRITE", List.of("zip")));
        var invalidSettings = new LinkedHashMap<>(map(invalidArgs.get("settings")));
        invalidSettings.put("targetFormat", "V9_00_00");
        invalidArgs.put("settings", invalidSettings);
        assertThrows(IllegalArgumentException.class, () -> f.call(McpMocExportDomain.PLAN, invalidArgs));
    }

    @Test
    void executeAcceptsCubism50DefaultAndExplicitTargetFormatsWithMatchingCoreVersion() throws Exception {
        // Default targetFormat omitted on Cubism 5.0-5.2 producing V5_0
        var defaultV50 = new Fixture();
        defaultV50.info = new MocInfo(MocVersion.V5_0, MocConsistency.CONSISTENT);
        var defaultRequest = defaultV50.plan("cubism-5-0-default");
        defaultV50.start(defaultRequest);
        defaultV50.worker.runNext();
        defaultV50.complete(true);
        var defaultResult = defaultV50.result("cubism-5-0-default");
        assertEquals("WRITTEN", defaultResult.get("outcome"), defaultResult.toString());
        var defaultManifest = map(defaultResult.get("manifest"));
        assertEquals("MOC_STATIC_PACKAGE", defaultManifest.get("format"));
        assertEquals("V5_0", map(defaultManifest.get("mocValidation")).get("version"));
        var defaultZip = McpMocPackageTest.unzip(defaultV50.written);
        var defaultModel = dev.turboism.sdk.json.Json.parseObject(defaultZip.get("model.model3.json"));
        var defaultRefs = map(defaultModel.get("FileReferences"));
        assertEquals("model.moc3", defaultRefs.get("Moc"));
        assertEquals(List.of("textures/texture_00.png", "textures/texture_01.png"), defaultRefs.get("Textures"));

        // Explicit V4_02_00 targetFormat producing V4_2
        var targetV42 = new Fixture();
        var targetSettings = new CubismMocExportSettings(
                0, 0, 100, false, false, false, false, true, false, Optional.of(CubismMocFormat.V4_02_00), true, false);
        targetV42.export = new CubismMocExport(
                McpMocPackageTest.moc(),
                targetV42.export.textures(),
                targetSettings,
                Optional.empty(),
                Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                Optional.empty());
        targetV42.info = new MocInfo(MocVersion.V4_2, MocConsistency.CONSISTENT);
        var planArgs = targetV42.args("target-v42", targetV42.grant("WRITE", List.of("zip")));
        planArgs.put("settings", McpMocPackage.project(targetSettings));
        var planned = targetV42.call(McpMocExportDomain.PLAN, planArgs);
        assertEquals(true, planned.get("ok"), planned.toString());
        targetV42.start(new LinkedHashMap<>(map(planned.get("executeRequest"))));
        targetV42.worker.runNext();
        targetV42.complete(true);
        var targetResult = targetV42.result("target-v42");
        assertEquals("WRITTEN", targetResult.get("outcome"), targetResult.toString());
        var targetManifest = map(targetResult.get("manifest"));
        assertEquals("MOC_STATIC_PACKAGE", targetManifest.get("format"));
        assertEquals("V4_2", map(targetManifest.get("mocValidation")).get("version"));
        assertEquals("V4_02_00", map(targetManifest.get("settings")).get("targetFormat"));
    }

    @Test
    void executePersistsFidelityReportAndEnforcesStrictFidelityPolicyBeforeWrite() throws Exception {
        // 1. Export V4_02_00 with BlendShape + BlendMode.ADVANCED without strict policy -> WRITTEN with report
        var relaxed = new Fixture();
        addAdvancedFeatures(relaxed);
        var v42Settings = new CubismMocExportSettings(
                0, 0, 100, false, false, false, false, true, false, Optional.of(CubismMocFormat.V4_02_00), true, false);
        relaxed.export = new CubismMocExport(
                McpMocPackageTest.moc(),
                relaxed.export.textures(),
                v42Settings,
                Optional.empty(),
                Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                Optional.empty());
        relaxed.info = new MocInfo(MocVersion.V4_2, MocConsistency.CONSISTENT);
        var relaxedArgs = relaxed.args("fidelity-relaxed", relaxed.grant("WRITE", List.of("zip")));
        relaxedArgs.put("settings", McpMocPackage.project(v42Settings));
        var relaxedPlan = relaxed.call(McpMocExportDomain.PLAN, relaxedArgs);
        assertEquals(true, relaxedPlan.get("ok"), relaxedPlan.toString());
        relaxed.start(new LinkedHashMap<>(map(relaxedPlan.get("executeRequest"))));
        relaxed.worker.runNext();
        relaxed.complete(true);
        var relaxedResult = relaxed.result("fidelity-relaxed");
        assertEquals("WRITTEN", relaxedResult.get("outcome"), relaxedResult.toString());
        var manifest = map(relaxedResult.get("manifest"));
        var fidelitySummary = map(manifest.get("fidelitySummary"));
        assertEquals(false, fidelitySummary.get("lossless"));
        assertEquals(2, ((Number) fidelitySummary.get("totalLossCount")).intValue());
        assertEquals(0, ((Number) fidelitySummary.get("bakedCount")).intValue());
        assertEquals(1, ((Number) fidelitySummary.get("approximatedCount")).intValue());
        assertEquals(1, ((Number) fidelitySummary.get("droppedCount")).intValue());
        assertEquals(McpMocPackage.PATH_FIDELITY_REPORT, fidelitySummary.get("reportPath"));

        var zip = McpMocPackageTest.unzip(relaxed.written);
        assertTrue(zip.containsKey(McpMocPackage.PATH_FIDELITY_REPORT));
        var reportDoc = dev.turboism.sdk.json.Json.parseObject(zip.get(McpMocPackage.PATH_FIDELITY_REPORT));
        assertEquals("V4_02_00", reportDoc.get("targetFormat"));
        assertEquals(2, ((List<?>) reportDoc.get("losses")).size());

        // 2. Strict failOnFidelityLoss rejects before export, grant consumption, and disk write
        var strict = new Fixture();
        addAdvancedFeatures(strict);
        strict.export = relaxed.export;
        strict.info = new MocInfo(MocVersion.V4_2, MocConsistency.CONSISTENT);
        var strictArgs = strict.args("fidelity-strict", strict.grant("WRITE", List.of("zip")));
        strictArgs.put("settings", McpMocPackage.project(v42Settings));
        strictArgs.put("failOnFidelityLoss", true);
        var strictPlan = strict.call(McpMocExportDomain.PLAN, strictArgs);
        assertEquals(true, strictPlan.get("ok"), strictPlan.toString());
        strict.start(new LinkedHashMap<>(map(strictPlan.get("executeRequest"))));
        strict.worker.runNext();
        var strictResult = strict.result("fidelity-strict");
        assertEquals("NOT_WRITTEN", strictResult.get("outcome"), strictResult.toString());
        assertEquals("FIDELITY_LOSS_REJECTED", strictResult.get("code"), strictResult.toString());
        assertEquals(0, strict.exports);
        assertEquals(0, strict.writes);
        assertEquals(0, strict.handle.closes);

        // 3. maxAllowedFidelityHandling = "approximated" rejects DROPPED BlendShape before write
        var capped = new Fixture();
        addAdvancedFeatures(capped);
        capped.export = relaxed.export;
        capped.info = new MocInfo(MocVersion.V4_2, MocConsistency.CONSISTENT);
        var cappedArgs = capped.args("fidelity-capped", capped.grant("WRITE", List.of("zip")));
        cappedArgs.put("settings", McpMocPackage.project(v42Settings));
        cappedArgs.put("maxAllowedFidelityHandling", "approximated");
        var cappedPlan = capped.call(McpMocExportDomain.PLAN, cappedArgs);
        assertEquals(true, cappedPlan.get("ok"), cappedPlan.toString());
        capped.start(new LinkedHashMap<>(map(cappedPlan.get("executeRequest"))));
        capped.worker.runNext();
        var cappedResult = capped.result("fidelity-capped");
        assertEquals("NOT_WRITTEN", cappedResult.get("outcome"), cappedResult.toString());
        assertEquals("FIDELITY_LOSS_REJECTED", cappedResult.get("code"), cappedResult.toString());
        assertEquals(0, capped.writes);

        // 4. Same model targeting V5_03_00 with failOnFidelityLoss = true succeeds losslessly
        var losslessV53 = new Fixture();
        addAdvancedFeatures(losslessV53);
        var v53Settings = new CubismMocExportSettings(
                0, 0, 100, false, false, false, false, true, false, Optional.of(CubismMocFormat.V5_03_00), true, false);
        losslessV53.export = new CubismMocExport(
                McpMocPackageTest.moc(),
                losslessV53.export.textures(),
                v53Settings,
                Optional.empty(),
                Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                Optional.empty());
        losslessV53.info = new MocInfo(MocVersion.V5_3, MocConsistency.CONSISTENT);
        var v53Args = losslessV53.args("fidelity-v53", losslessV53.grant("WRITE", List.of("zip")));
        v53Args.put("settings", McpMocPackage.project(v53Settings));
        v53Args.put("failOnFidelityLoss", true);
        var v53Plan = losslessV53.call(McpMocExportDomain.PLAN, v53Args);
        assertEquals(true, v53Plan.get("ok"), v53Plan.toString());
        losslessV53.start(new LinkedHashMap<>(map(v53Plan.get("executeRequest"))));
        losslessV53.worker.runNext();
        losslessV53.complete(true);
        var v53Result = losslessV53.result("fidelity-v53");
        assertEquals("WRITTEN", v53Result.get("outcome"), v53Result.toString());
        var v53Summary = map(map(v53Result.get("manifest")).get("fidelitySummary"));
        assertEquals(true, v53Summary.get("lossless"));
        assertEquals(0, ((Number) v53Summary.get("totalLossCount")).intValue());
    }

    @Test
    void nizimaExportPlansExecutesThreeBundleArchiveAndFailsClosedWithoutSavedCmo3OrBudget() throws Exception {
        // 1. Unsaved document (no filePath) fails closed at plan time.
        var unsaved = new Fixture();
        var unsavedArgs = unsaved.args("nizima-unsaved", unsaved.grant("WRITE", List.of("zip")));
        var unsavedSettings = new LinkedHashMap<>(map(unsavedArgs.get("settings")));
        unsavedSettings.put("exportType", "NIZIMA");
        unsavedSettings.put("nizimaModelName", "hero");
        unsavedSettings.put("nizimaPreviewTextureScale", 1);
        unsavedArgs.put("settings", unsavedSettings);
        unsavedArgs.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 65536, "maxTotalPixels", 16));
        var unsavedPlan = unsaved.call(McpMocExportDomain.PLAN, unsavedArgs);
        assertEquals(false, unsavedPlan.get("ok"), unsavedPlan.toString());
        assertEquals("SOURCE_CMO3_UNAVAILABLE", unsavedPlan.get("error"), unsavedPlan.toString());
        assertEquals(0, unsaved.exports);

        // 2. Saved .cmo3 but tight pixel budget (main 4 + preview 4 = 8 > 4) fails closed at plan time.
        java.nio.file.Path cmo3RelativePath = java.nio.file.Path.of("hero.cmo3");
        byte[] cmo3Bytes = "CMO3-DOMAIN-TEST".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        var tightBudget = new Fixture();
        tightBudget.documentFilePath = Optional.of(cmo3RelativePath);
        var tightArgs = tightBudget.args("nizima-tight", tightBudget.grant("WRITE", List.of("zip")));
        tightArgs.put("settings", unsavedSettings);
        tightArgs.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 65536, "maxTotalPixels", 4));
        var tightPlan = tightBudget.call(McpMocExportDomain.PLAN, tightArgs);
        assertEquals(false, tightPlan.get("ok"), tightPlan.toString());
        assertEquals("BUDGET_EXCEEDED", tightPlan.get("error"), tightPlan.toString());

        // 3. Full NIZIMA plan -> execute -> result succeeds and writes three-bundle ZIP.
        var f = new Fixture();
        f.documentFilePath = Optional.of(cmo3RelativePath);
        var nizimaSettings = McpMocPackage.settings(unsavedSettings);
        var previewTextures = List.of(
                new CubismExportTexture(2, 1, new int[] {0xff112233, 0xff223344}),
                new CubismExportTexture(1, 2, new int[] {0xff445566, 0xff556677}));
        var nizimaBundle = new CubismMocExport.NizimaBundle(
                "hero", previewTextures, Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON), "hero.cmo3", cmo3Bytes);
        f.export = new CubismMocExport(
                McpMocPackageTest.moc(),
                McpMocPackageTest.export().textures(),
                nizimaSettings,
                Optional.empty(),
                Optional.of(McpMocPackageTest.NATIVE_MODEL_JSON),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(nizimaBundle));
        var planArgs = f.args("nizima-ok", f.grant("WRITE", List.of("zip")));
        planArgs.put("settings", unsavedSettings);
        planArgs.put("budgets", Map.of("maxMocBytes", 1024, "maxArchiveBytes", 65536, "maxTotalPixels", 16));
        var planned = f.call(McpMocExportDomain.PLAN, planArgs);
        assertEquals(true, planned.get("ok"), planned.toString());
        f.start(new LinkedHashMap<>(map(planned.get("executeRequest"))));
        f.worker.runNext();
        f.complete(true);
        var result = f.result("nizima-ok");
        assertEquals("WRITTEN", result.get("outcome"), result.toString());
        var manifest = map(result.get("manifest"));
        assertEquals("MOC_NIZIMA_PACKAGE", manifest.get("format"));
        var outerZip = McpMocPackageTest.unzip(f.written);
        assertTrue(outerZip.containsKey("export.zip"));
        assertTrue(outerZip.containsKey("preview.zip"));
        assertTrue(outerZip.containsKey("original.zip"));
        var originalZip = McpMocPackageTest.unzip(outerZip.get("original.zip"));
        assertArrayEquals(cmo3Bytes, originalZip.get("hero.cmo3"));
    }

    private static void addAdvancedFeatures(Fixture fixture) {
        fixture.modelParameters.add(proxy(Parameter.class, (name, args) -> switch (name) {
            case "id" -> new ParameterId("ParamBlendSmile");
            case "name" -> Optional.of("Blend Smile");
            case "type" -> ParameterType.BLEND_SHAPE;
            case "repeat" -> Optional.of(false);
            default -> throw new UnsupportedOperationException(name);
        }));
        fixture.modelDrawables.add(proxy(Drawable.class, (name, args) -> switch (name) {
            case "id" -> new ArtMeshId("ArtMeshAdv");
            case "name" -> "Advanced Mesh";
            case "blendMode" -> BlendMode.ADVANCED;
            case "multiplyColor" -> new Color(1.0f, 1.0f, 1.0f, 1.0f);
            case "screenColor" -> new Color(0.0f, 0.0f, 0.0f, 1.0f);
            case "invertedMask" -> false;
            case "parameterIds" -> List.of(new ParameterId("ParamBlendSmile"));
            case "parentDeformerId" -> Optional.<DeformerId>empty();
            default -> throw new UnsupportedOperationException(name);
        }));
    }
}
