package dev.turboism.plugin.mcp.domain.session.reference;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class McpModelTemplateDomainTest {

    @Test
    void schemasAndUnavailableServiceRemainDiscoverable() {
        final McpToolCatalog tools = tools(ModelTemplateService.unavailable(), UserFileAccessService.unavailable());
        assertEquals(6, tools.definitions().size());
        assertTrue(tools.definitions().stream()
                .allMatch(d -> d.containsKey("inputSchema") && d.containsKey("outputSchema")));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpModelTemplateDomain.LIST, Map.of())).get("availability"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpModelTemplateDomain.CREATE, Map.of("name", "rig")))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpModelTemplateDomain.DELETE, Map.of("templateId", "local:rig")))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpModelTemplateDomain.PREVIEW, Map.of("templateId", "local:rig")))
                        .get("availability"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpModelTemplateDomain.APPLY, Map.of("templateId", "local:rig")))
                        .get("code"));
    }

    @Test
    void versionGatingExcludes50xAndIncludes51PlusForAllTools() {
        final McpToolCatalog tools = tools(ModelTemplateService.unavailable(), UserFileAccessService.unavailable());
        final List<String> expectedVersions =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        assertFalse(expectedVersions.isEmpty());
        assertTrue(expectedVersions.contains("5.1.00"));
        assertTrue(expectedVersions.contains("5.3.05"));
        for (final String legacy : List.of("5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06")) {
            assertFalse(expectedVersions.contains(legacy), () -> "Unexpected legacy version " + legacy);
        }

        final Map<String, String> expectedCapabilities = Map.of(
                McpModelTemplateDomain.LIST, "cubism.editor-model.template.read",
                McpModelTemplateDomain.PREVIEW, "cubism.editor-model.template.read",
                McpModelTemplateDomain.CREATE, "cubism.editor-model.template.write",
                McpModelTemplateDomain.IMPORT, "cubism.editor-model.template.write",
                McpModelTemplateDomain.DELETE, "cubism.editor-model.template.write",
                McpModelTemplateDomain.APPLY, "cubism.editor-model.template.write");

        for (final Map.Entry<String, String> entry : expectedCapabilities.entrySet()) {
            final McpRegisteredTool tool = tools.registration(entry.getKey());
            assertNotNull(tool, () -> "Missing tool registration for " + entry.getKey());
            final McpVersionSupport support = tool.versionSupport();
            assertTrue(support.scoped(), () -> "Expected scoped version support on " + entry.getKey());
            assertEquals(entry.getValue(), support.providerCapabilityId());
            assertEquals(expectedVersions, support.supportedVersions());
            assertEquals(1, support.operations().size());
            final McpVersionSupport.OperationSupport op = support.operations().get(0);
            assertEquals(expectedVersions, op.supportedVersions());
            assertEquals(
                    McpModelTemplateDomain.APPLY.equals(entry.getKey())
                            ? McpVersionSupport.UndoVerification.RUNTIME_VERIFIED
                            : McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                    op.undoVerification());
        }
    }

    @Test
    void crudPreviewAndApplyRouteThroughSdkContract() {
        final AtomicReference<ModelTemplateService.ImportRequest> capturedImport = new AtomicReference<>();
        final AtomicReference<ModelTemplateService.ApplyRequest> capturedApply = new AtomicReference<>();
        final ModelTemplateService service = new ModelTemplateService() {
            @Override
            public TemplateCatalog list() {
                return new TemplateCatalog(
                        true,
                        List.of(new TemplateEntry("local:head", "head", Scope.LOCAL, "Alice", "Head rig", true, 0)));
            }

            @Override
            public TemplateEntry create(final CreateRequest request) {
                return new TemplateEntry(
                        "local:" + request.name(),
                        request.name(),
                        Scope.LOCAL,
                        request.author(),
                        request.description(),
                        true,
                        0);
            }

            @Override
            public TemplateEntry importTemplate(final ImportRequest request) {
                capturedImport.set(request);
                return new TemplateEntry(
                        "local:" + request.name(),
                        request.name(),
                        Scope.LOCAL,
                        request.author(),
                        request.description(),
                        false,
                        0);
            }

            @Override
            public boolean delete(final String templateId) {
                return "local:head".equals(templateId);
            }

            @Override
            public TemplatePreview preview(final PreviewRequest request) {
                return new TemplatePreview(
                        true,
                        request.templateId(),
                        List.of("TplMeshFace"),
                        List.of("ArtMeshFace"),
                        List.of(new ArtMeshMapping("TplMeshFace", "ArtMeshFace")),
                        List.of("DefHead"),
                        List.of("ParamAngleX"));
            }

            @Override
            public ApplyResult apply(final ApplyRequest request) {
                capturedApply.set(request);
                return new ApplyResult(
                        request.templateId(),
                        request.idMergeMode(),
                        List.of(new ArtMeshMapping("TplMeshFace", "ArtMeshFace")),
                        List.of("DefHead"),
                        List.of("ParamAngleX"),
                        5,
                        12);
            }
        };

        final byte[] cmo3Payload = new byte[] {1, 2, 3, 4};
        final FakeReadFileService files = new FakeReadFileService(cmo3Payload);
        final McpExecutionBridge execution = new McpExecutionBridge(new FakeDirectUiScheduler());
        final McpFileGrantDomain grants = new McpFileGrantDomain(files, execution);
        final McpToolCatalog grantTools = grants.tools();
        final McpToolCatalog templateTools =
                new McpModelTemplateDomain(facade(service), files, grants, execution).tools();

        final Map<?, ?> listed = result(templateTools.call(McpModelTemplateDomain.LIST, Map.of()));
        assertEquals(true, listed.get("ok"));
        assertEquals(1, ((List<?>) listed.get("templates")).size());

        final Map<?, ?> created = result(templateTools.call(
                McpModelTemplateDomain.CREATE,
                Map.of("name", "head", "author", "Alice", "description", "Head rig", "overwrite", true)));
        assertEquals(true, created.get("ok"));
        assertEquals("local:head", ((Map<?, ?>) created.get("template")).get("id"));

        final String grantId = McpRequestRegistry.inSession("session-1", () -> {
            final Map<?, ?> granted = result(grantTools.call(
                    McpFileGrantDomain.REQUEST,
                    Map.of(
                            "operationId", "op-import-1",
                            "purpose", "Import template",
                            "mode", "READ",
                            "allowedExtensions", List.of("cmo3"))));
            return (String) granted.get("grantId");
        });
        assertNotNull(grantId);

        final Map<?, ?> imported = McpRequestRegistry.inSession(
                "session-1",
                () -> result(templateTools.call(
                        McpModelTemplateDomain.IMPORT,
                        Map.of("grantId", grantId, "name", "imported_rig", "author", "Bob"))));
        assertEquals(true, imported.get("ok"));
        assertArrayEquals(cmo3Payload, capturedImport.get().cmo3Bytes());
        assertEquals("imported_rig", capturedImport.get().name());

        final Map<?, ?> previewed =
                result(templateTools.call(McpModelTemplateDomain.PREVIEW, Map.of("templateId", "local:head")));
        assertEquals(true, previewed.get("ok"));
        assertEquals(List.of("DefHead"), previewed.get("templateDeformerIds"));

        final Map<?, ?> applied = result(templateTools.call(
                McpModelTemplateDomain.APPLY,
                Map.of(
                        "templateId",
                        "local:head",
                        "idMergeMode",
                        "ADD",
                        "replaceAutoMappings",
                        true,
                        "artMeshMappings",
                        List.of(Map.of("templateArtMeshId", "TplMeshFace", "targetArtMeshId", "ArtMeshFace")),
                        "mergeOptions",
                        Map.of(
                                "physicsNameMergeMode",
                                "RENAME",
                                "motionSyncNameMergeMode",
                                "SKIP",
                                "parameterGroupLabelColor",
                                Map.of("mode", "USE_SPECIFIED", "presetColor", "RED"),
                                "partLabelColor",
                                Map.of("mode", "USE_TEMPLATE")))));
        assertEquals(true, applied.get("ok"));
        assertEquals("ADD", applied.get("idMergeMode"));
        assertEquals(List.of("DefHead"), applied.get("addedDeformerIds"));
        assertEquals(ModelTemplateService.IdMergeMode.ADD, capturedApply.get().idMergeMode());
        assertTrue(capturedApply.get().replaceAutoMappings());
        assertEquals(
                ModelTemplateService.NameMergeMode.RENAME,
                capturedApply.get().mergeOptions().physicsNameMergeMode());
        assertEquals(
                ModelTemplateService.NameMergeMode.SKIP,
                capturedApply.get().mergeOptions().motionSyncNameMergeMode());
        assertEquals(
                ModelTemplateService.LabelColorMergeMode.USE_SPECIFIED,
                capturedApply.get().mergeOptions().parameterGroupLabelColor().mode());
        assertInstanceOf(
                dev.turboism.sdk.ui.appearance.NativeLabelColor.Preset.class,
                capturedApply.get().mergeOptions().parameterGroupLabelColor().specifiedColor());
        assertEquals(
                ModelTemplateService.LabelColorMergeMode.USE_TEMPLATE,
                capturedApply.get().mergeOptions().partLabelColor().mode());

        final Map<?, ?> deleted =
                result(templateTools.call(McpModelTemplateDomain.DELETE, Map.of("templateId", "local:head")));
        assertEquals(true, deleted.get("ok"));
        assertEquals(true, deleted.get("deleted"));
    }

    private static McpToolCatalog tools(final ModelTemplateService service, final UserFileAccessService files) {
        final McpExecutionBridge execution = new McpExecutionBridge(new FakeDirectUiScheduler());
        final McpFileGrantDomain grants = new McpFileGrantDomain(files, execution);
        return new McpModelTemplateDomain(facade(service), files, grants, execution).tools();
    }

    private static CubismFacade facade(final ModelTemplateService service) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("templates")) return service;
                    throw new AssertionError(method.getName());
                });
    }

    private static Map<?, ?> result(final Map<String, Object> envelope) {
        return assertInstanceOf(Map.class, envelope.get("structuredContent"));
    }

    private static final class FakeReadFileService implements UserFileAccessService {
        private final byte[] payload;

        FakeReadFileService(final byte[] payload) {
            this.payload = payload;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            final UserFileHandle handle = new UserFileHandle() {
                private UserFileHandleState state = UserFileHandleState.ACTIVE;

                @Override
                public String id() {
                    return "handle-1";
                }

                @Override
                public String displayName() {
                    return "sample.cmo3";
                }

                @Override
                public UserFileMode mode() {
                    return request.mode();
                }

                @Override
                public UserFileLifetime lifetime() {
                    return request.lifetime();
                }

                @Override
                public UserFileHandleState state() {
                    return state;
                }

                @Override
                public void revoke() {
                    state = UserFileHandleState.REVOKED;
                }

                @Override
                public void close() {
                    state = UserFileHandleState.CLOSED;
                }
            };
            return CompletableFuture.completedFuture(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(payload), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytesBounded(
                final UserFileHandle handle, final int maxBytes) {
            return readBytes(handle, maxBytes);
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(
                final UserFileHandle handle, final byte[] content) {
            throw new UnsupportedOperationException();
        }
    }
}
