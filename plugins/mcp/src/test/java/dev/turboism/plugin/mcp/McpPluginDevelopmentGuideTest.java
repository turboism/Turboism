package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.PermissionIds;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class McpPluginDevelopmentGuideTest {

    private static final String GUIDE_RESOURCE = "/META-INF/turboism/guides/plugin-development.md";
    private static final Pattern MAX_ARTIFACT_BYTES_PATTERN =
            Pattern.compile("MAX_ARTIFACT_BYTES\\s*=\\s*(\\d+)L\\s*\\*\\s*1024L\\s*\\*\\s*1024L");
    private static final Pattern SELF_REGISTER_SUBSCRIBERS_PATTERN =
            Pattern.compile("register_event_subscribers\\((?:self\\.)?ctx,\\s*self\\)");
    private static final Pattern PROHIBITION_PREFIX_PATTERN =
            Pattern.compile("(?i)(?:do\\s+\\*{0,2}not\\*{0,2}|never)\\b");
    private static final List<String> BEFORE_VETO_EVENTS = List.of(
            "ProjectFileLifecycleEvent.BeforeVeto",
            "DocumentArchiveLifecycleEvent.BeforeVeto",
            "EditorExitEvent.BeforeVeto",
            "HistoryLifecycleEvent.BeforeVeto",
            "EditorClipboardLifecycleEvent.BeforeVeto",
            "TextureAtlasLifecycleEvent.BeforeVeto",
            "ModelImageLifecycleEvent.BeforeVeto",
            "BackupLifecycleEvent.BeforeVeto",
            "ExportLifecycleEvent.BeforeVeto",
            "ImportLifecycleEvent.BeforeVeto",
            "ExternalAppLinkLifecycleEvent.BeforeVeto",
            "EditSessionLifecycleEvent.BeforeVeto",
            "TemporaryDeformLifecycleEvent.BeforeVeto",
            "ModelObjectLifecycleEvent.BeforeVeto",
            "AuthoringTransactionLifecycleEvent.BeforeVeto",
            "PhysicsSettingsLifecycleEvent.BeforeVeto",
            "PhysicsSimulatorLifecycleEvent.BeforeVeto",
            "PhysicsBakeLifecycleEvent.BeforeVeto",
            "ModelTemplateLifecycleEvent.BeforeVeto",
            "MeshEditLifecycleEvent.BeforeVeto",
            "PsdTextureReplaceLifecycleEvent.BeforeVeto",
            "AnimationResourceLifecycleEvent.BeforeVeto",
            "ParameterControllerLifecycleEvent.BeforeVeto",
            "ParameterStructureLifecycleEvent.BeforeVeto",
            "ShapeCopyPasteLifecycleEvent.BeforeVeto",
            "AnimationParameterBookmarkLifecycleEvent.BeforeVeto",
            "AnimationParameterGroupLifecycleEvent.BeforeVeto",
            "OwViewerLifecycleEvent.BeforeVeto",
            "MirrorRelationLifecycleEvent.BeforeVeto",
            "DeformPathLifecycleEvent.BeforeVeto",
            "ModelExtensionLifecycleEvent.BeforeVeto",
            "BlendShapeLifecycleEvent.BeforeVeto",
            "ModelingCommandLifecycleEvent.BeforeVeto",
            "ActionInvocationEvent.BeforeVeto",
            "WorkspaceLifecycleEvent.BeforeVeto");

    @Test
    void bundledPluginDevelopmentGuideMatchesRuntimeAndDocsContracts() throws Exception {
        final String guide;
        try (InputStream stream = McpPluginDevelopmentGuideTest.class.getResourceAsStream(GUIDE_RESOURCE)) {
            assertNotNull(stream, "Bundled plugin-development.md resource must exist");
            guide = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertFalse(
                guide.contains("Run one worker process for Python operations."),
                "Guide must not claim a single shared worker process for all Python operations");
        assertFalse(
                guide.contains("../../docs/RELEASING.md"),
                "Guide must not contain a broken relative ../../docs/RELEASING.md link");
        assertFalse(
                guide.contains("defaults `requiresCubism` to `false` when omitted"),
                "Guide must not claim Plugin Directory preflight defaults requiresCubism to false when omitted");
        assertFalse(
                guide.contains("keep catalog-distributed ZIPs at or below `16 MiB`"),
                "Guide must not require catalog-distributed Python ZIPs to stay at or below 16 MiB");
        assertFalse(
                guide.contains("recommended cap of `16 MiB`"),
                "Guide must not claim PluginCatalogVerifier enforces a 16 MiB cap");
        assertFalse(
                guide.contains("| `turboismApi` | 2–5 | No |"),
                "Guide must not mark turboismApi as optional across all schema versions");
        assertFalse(
                guide.contains("Defaults to `[0.70.0,1.0.0)` when omitted."),
                "Guide must not claim turboismApi unconditionally defaults to [0.70.0,1.0.0) when omitted");
        assertTrue(
                guide.contains("| `turboismApi` | 2–5 | Yes (v3+) |"),
                "Guide must mark turboismApi as Yes (v3+) in the Python manifest field table");
        assertTrue(
                guide.contains("Only `schemaVersion == 2` may omit `turboismApi`"),
                "Guide must document that only schemaVersion == 2 may omit turboismApi with deprecated fallback");

        assertTrue(
                guide.contains("dedicated companion CPython worker"),
                "Guide must document the dedicated companion CPython worker model for full-lifecycle Python plugins");
        assertTrue(
                guide.contains("spawnWorker"),
                "Guide must mention dedicated worker spawning via spawnWorker for elevated scripts");

        assertTrue(
                guide.contains("Omitting `environment` or setting it to `null` defaults `requiresCubism` to `true`"),
                "Guide must document that omitting or null environment defaults requiresCubism to true across all schema versions");
        assertTrue(
                guide.contains(
                        "only an explicit `environment` object that omits `requiresCubism` defaults it to `false`"),
                "Guide must document the schema v3-v5 explicit-object exception for requiresCubism");
        assertTrue(
                guide.contains("Plugin Directory preflight requires a root `cubism-versions.json` sidecar file"),
                "Guide must document that requiresCubism: true requires root cubism-versions.json in preflight");
        assertTrue(
                guide.contains("`zip.cubismVersions`"),
                "Guide must document the zip.cubismVersions preflight error for missing cubism-versions.json");

        assertTrue(
                guide.contains("turboism.plugin-cubism-versions/v1"),
                "Guide must document the cubism-versions.json sidecar format");
        assertTrue(
                guide.contains("turboism-plugin init"),
                "Guide must document the official turboism-plugin init subcommand");
        assertTrue(
                guide.contains("turboism-plugin validate"),
                "Guide must document the official turboism-plugin validate subcommand");
        assertTrue(
                guide.contains("turboism-plugin package"),
                "Guide must document the official turboism-plugin package subcommand");
        assertTrue(
                guide.contains("--cubism-versions"),
                "Guide must document turboism-plugin --cubism-versions scaffolding flag");
        assertTrue(
                guide.contains("--full-feature-versions"),
                "Guide must document turboism-plugin --full-feature-versions scaffolding flag");

        final int knownPermissionCount = PermissionIds.KNOWN_IDS.size();
        assertTrue(
                guide.contains("currently `" + knownPermissionCount + "` canonical permissions"),
                "Guide section 2.3 must match PermissionIds.KNOWN_IDS.size() (" + knownPermissionCount + ")");
        assertTrue(
                guide.contains("`PermissionIds` catalog (`" + knownPermissionCount + "` permissions)"),
                "Guide section 3.1 must match PermissionIds.KNOWN_IDS.size() (" + knownPermissionCount + ")");
        assertTrue(
                guide.contains("the `" + knownPermissionCount + "`-entry `PermissionIds` catalog"),
                "Guide section 3.4 must match PermissionIds.KNOWN_IDS.size() (" + knownPermissionCount + ")");

        for (final String permissionId : PermissionIds.KNOWN_IDS) {
            if (permissionId.endsWith(".intercept")) {
                assertTrue(
                        guide.contains("`" + permissionId + "`"),
                        "Guide must document intercept permission " + permissionId);
            }
        }
        for (final String beforeVetoEvent : BEFORE_VETO_EVENTS) {
            assertTrue(
                    guide.contains("`" + beforeVetoEvent + "`"),
                    "Guide must document BeforeVeto event " + beforeVetoEvent);
        }
        assertTrue(
                guide.contains(
                        "`AnimationParameterGroupLifecycleEvent.BeforeVeto` and model-mutation `Before` events require `turboism.cubism.model.intercept`"),
                "Guide must document that AnimationParameterGroupLifecycleEvent.BeforeVeto requires turboism.cubism.model.intercept");

        final int expectedMaxArtifactMiB = resolveCatalogVerifierMaxArtifactMiB();
        final long expectedMaxArtifactBytes = expectedMaxArtifactMiB * 1024L * 1024L;
        assertTrue(
                guide.contains("PluginCatalogVerifier.MAX_ARTIFACT_BYTES = " + expectedMaxArtifactMiB + " MiB"),
                "Guide must align with PluginCatalogVerifier.MAX_ARTIFACT_BYTES (" + expectedMaxArtifactMiB + " MiB)");
        assertTrue(
                guide.contains("`" + expectedMaxArtifactBytes + "` bytes"),
                "Guide must document the exact Beta artifact byte cap (" + expectedMaxArtifactBytes + " bytes)");
        assertTrue(
                guide.contains("Stable-channel (`<= 0.70.16`) Java plugins"),
                "Guide must scope the 16 MiB cap to Stable-channel (<= 0.70.16) Java plugins only");

        for (final String field : List.of(
                "`format`",
                "`category`",
                "`tags`",
                "`lifecycle`",
                "`capabilities`",
                "`eventExports`",
                "`eventImports`",
                "`eventContracts`")) {
            assertTrue(guide.contains(field), "Guide schema table must document " + field);
        }

        assertTrue(
                guide.contains("`\"py\"` or `\"python\"`"),
                "Guide must document that language accepts both \"py\" and \"python\"");
        assertTrue(guide.contains("`README_ja.md`"), "Guide must document README_ja.md support");
        assertTrue(guide.contains("`README_ko.md`"), "Guide must document README_ko.md support");
        assertTrue(
                guide.contains("https://turboism.dev/docs/en/beta/build-a-plugin/python-sdk"),
                "Guide must link to the Beta Python SDK documentation");
        assertTrue(
                guide.contains("https://github.com/turboism/Turboism/blob/main/docs/RELEASING.md"),
                "Guide must link to the full GitHub URL for docs/RELEASING.md");

        assertTrue(
                guide.contains("`EventThreadAffinity.UI`"),
                "Guide must document EventThreadAffinity.UI rejection for out-of-process Python subscribers");
        assertTrue(
                guide.contains("`EventThreadAffinity.ASYNC`"),
                "Guide must instruct Python subscribers to use EventThreadAffinity.ASYNC");
        assertTrue(
                guide.contains("`UnsupportedOperationException`"),
                "Guide must document the fail-fast UnsupportedOperationException when Python requests EventThreadAffinity.UI");
        assertTrue(
                guide.contains("`UiScheduler.runOnUiThread`"),
                "Guide must instruct Python subscribers to marshal UI work via UiScheduler.runOnUiThread");
        assertTrue(
                guide.contains("`AuthoringTransactionService`"),
                "Guide must instruct Python subscribers to marshal model writes via AuthoringTransactionService");
        assertTrue(
                guide.contains("Phase-aware callback cleanup"),
                "Guide must document phase-aware init()/enable() callback cleanup boundaries");
        assertFalse(
                guide.contains("EventBus.subscribeDescriptor"),
                "Guide must not reference internal EventBus.subscribeDescriptor wire overload");
        assertFalse(
                guide.contains("register them with `register_event_subscribers(ctx, self)`"),
                "Guide must not instruct calling register_event_subscribers(ctx, self) on entrypoint @subscribe_event handlers");
        assertFalse(
                guide.contains("register them with `register_event_subscribers(self.ctx, self)`"),
                "Guide must not instruct calling register_event_subscribers(self.ctx, self) on entrypoint @subscribe_event handlers");
        final Matcher selfRegisterMatcher = SELF_REGISTER_SUBSCRIBERS_PATTERN.matcher(guide);
        while (selfRegisterMatcher.find()) {
            final int contextStart = Math.max(0, selfRegisterMatcher.start() - 48);
            final String precedingContext = guide.substring(contextStart, selfRegisterMatcher.start());
            assertTrue(
                    PROHIBITION_PREFIX_PATTERN.matcher(precedingContext).find(),
                    "Guide must only mention register_event_subscribers(..., self) inside an explicit prohibition: "
                            + guide.substring(contextStart, selfRegisterMatcher.end()));
        }
        assertTrue(
                guide.contains(
                        "automatically discovers and registers `@subscribe_event` handlers on the plugin entrypoint"),
                "Guide must document that entrypoint @subscribe_event handlers are automatically discovered and registered");
        assertTrue(
                guide.contains(
                        "do **not** also call `register_event_subscribers(ctx, self)` on the entrypoint or each event will fire twice"),
                "Guide must warn against calling register_event_subscribers(ctx, self) on the entrypoint");
        assertTrue(
                guide.contains(
                        "Call `register_event_subscribers(ctx, helper)` manually only for standalone non-entrypoint helper objects"),
                "Guide must scope manual register_event_subscribers(ctx, helper) to standalone non-entrypoint helper objects");
        assertFalse(
                guide.contains(
                        "close the returned registration handle in `disable()` or enroll it in `ctx.disposable_scope()`"),
                "Guide must not describe register_event_subscribers(ctx, helper) as returning a single registration handle");
        assertTrue(
                guide.contains(
                        "it returns a `list[Registration]`, so iterate over the returned list to close each registration handle in `disable()` or enroll each handle in `ctx.disposable_scope()`"),
                "Guide must document that register_event_subscribers(ctx, helper) returns list[Registration] to iterate and close/enroll each handle");
        assertTrue(
                guide.contains("`no_failure_interception=True`") && guide.contains("`@ExceptionAdvice`"),
                "Guide must document @subscribe_event(..., no_failure_interception=True) skipping @ExceptionAdvice failure interception");
        assertTrue(
                guide.contains("`scripts/python-sdk-static-permission-manifest.json`"),
                "Guide must reference scripts/python-sdk-static-permission-manifest.json for static SDK permission gating");
        assertTrue(
                guide.contains("`PluginContext.cubism()`"),
                "Guide must document PluginContext.cubism() session permission narrowing");
        assertTrue(
                guide.contains("`HostTableSurface`") && guide.contains("`HostPanelSurface`"),
                "Guide must document narrowed host surface event permission boundaries");

        for (final String disallowedExt : List.of(".pyc", ".pyo", ".whl", ".egg")) {
            assertTrue(
                    guide.contains("`" + disallowedExt + "`"),
                    "Guide must document disallowed ZIP bytecode/archive extension " + disallowedExt);
        }
        assertTrue(
                guide.contains("`ARCHIVE_DISALLOWED_EXTENSION`"),
                "Guide must document ARCHIVE_DISALLOWED_EXTENSION error code for disallowed ZIP extensions");
        for (final String nativeExt : List.of(".so", ".pyd", ".dll", ".dylib", ".so.<n>")) {
            assertTrue(
                    guide.contains("`" + nativeExt + "`"),
                    "Guide must document disallowed ZIP native binary extension " + nativeExt);
        }
        assertTrue(
                guide.contains("`ARCHIVE_NATIVE_BINARY_DISALLOWED`"),
                "Guide must document ARCHIVE_NATIVE_BINARY_DISALLOWED error code for native binaries in ZIPs");

        assertTrue(
                guide.contains("`scripts/python_sdk_template/python-ast-rules.json`"),
                "Guide must reference scripts/python_sdk_template/python-ast-rules.json for static AST auditing");
        for (final String astCategory : List.of(
                "filesystemModules", "processModules", "networkModules", "nativeUnsafeModules", "dynamicModules")) {
            assertTrue(
                    guide.contains("`" + astCategory + "`"),
                    "Guide must document static AST audit rule category " + astCategory);
        }

        assertTrue(
                guide.contains("canvasOverlayCapabilities"),
                "Guide must document UiHostCapabilityService.canvasOverlayCapabilities()");
        assertTrue(
                guide.contains("openCanvasOverlay"),
                "Guide must document UiHostCapabilityService.openCanvasOverlay(OverlayContribution)");
        assertTrue(
                guide.contains("`CanvasOverlaySurface`")
                        && guide.contains("`CanvasOverlayScene`")
                        && guide.contains("`CanvasOverlayPointerListener`"),
                "Guide must document CanvasOverlaySurface, CanvasOverlayScene, and CanvasOverlayPointerListener");
        assertTrue(
                guide.contains("`turboism.ui.overlay.contribute`"),
                "Guide must document the turboism.ui.overlay.contribute permission for canvas overlays");

        assertFalse(
                guide.contains("turboism._runtime.SdkInputStream"),
                "Guide must not reference private turboism._runtime.SdkInputStream");
        assertTrue(
                guide.contains("from turboism import SdkInputStream"),
                "Guide must document root package import from turboism import SdkInputStream");
        assertTrue(
                guide.contains("do **not** import from the private internal module `turboism._runtime`"),
                "Guide must prohibit importing from private turboism._runtime");
        assertTrue(
                guide.contains("from turboism import SdkWritableStream")
                        && guide.contains("java.io.OutputStream")
                        && guide.contains("write(data: bytes, /)"),
                "Guide must document SdkWritableStream root export, java.io.OutputStream mapping, and write(data: bytes, /) protocol");
        assertTrue(
                guide.contains("from turboism import ClosableSdkObject")
                        && guide.contains("AutoCloseable")
                        && guide.contains("`close()`"),
                "Guide must document ClosableSdkObject root export, AutoCloseable proxy semantics, and close() / context-manager support");
        assertTrue(
                guide.contains("java.nio.charset.Charset") && guide.contains("Python `str` charset names"),
                "Guide must document java.nio.charset.Charset mapping to Python str charset names");
        assertTrue(
                guide.contains("EditorFileCommand.CSV_IMPORT_MODEL_IDS")
                        && guide.contains("EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER")
                        && guide.contains("`turboism.cubism.model.write`"),
                "Guide must document turboism.cubism.model.write requirement for CSV_IMPORT_MODEL_IDS and CSV_IMPORT_MODEL_IDS_PARAMETER");
        assertTrue(
                guide.contains("CubismOperation.IMPORT_MODEL_IDS")
                        && guide.contains("`Before`/`On`/`After`")
                        && guide.contains("CubismOperationOrigin.TURBOISM_API"),
                "Guide must document CubismOperation.IMPORT_MODEL_IDS Before/On/After lifecycle under TURBOISM_API");
    }

    @Test
    @SuppressWarnings("unchecked")
    void developTurboismPluginPromptMatchesCurrentPythonSchemaAndCliContracts() {
        final Map<String, Object> rendered = McpPromptCatalog.defaults().get("develop_turboism_plugin", Map.of());
        final List<Map<String, Object>> messages = (List<Map<String, Object>>) rendered.get("messages");
        assertNotNull(messages, "develop_turboism_plugin prompt must return messages");
        assertFalse(messages.isEmpty(), "develop_turboism_plugin prompt must include at least one message");
        final Map<String, Object> content =
                (Map<String, Object>) messages.get(0).get("content");
        final String promptText = (String) content.get("text");
        assertNotNull(promptText, "develop_turboism_plugin prompt text must not be null");

        assertFalse(
                promptText.contains("plugin.json schema 2"),
                "develop_turboism_plugin prompt must not recommend legacy plugin.json schema 2");
        assertTrue(
                promptText.contains("plugin.json schema 3 to 5"),
                "develop_turboism_plugin prompt must recommend plugin.json schema 3 to 5");
        assertTrue(
                promptText.contains("schemaVersion 3"),
                "develop_turboism_plugin prompt must note default schemaVersion 3");
        assertTrue(
                promptText.contains("script.json schema 2"),
                "develop_turboism_plugin prompt must preserve script.json schema 2 guidance");
        assertTrue(
                promptText.contains("turboism-plugin"),
                "develop_turboism_plugin prompt must reference the official turboism-plugin CLI");
        assertTrue(
                promptText.contains("init") && promptText.contains("validate") && promptText.contains("package"),
                "develop_turboism_plugin prompt must mention init, validate, and package CLI subcommands");
        assertTrue(
                promptText.contains("cubism-versions.json"),
                "develop_turboism_plugin prompt must remind authors about cubism-versions.json");
        assertTrue(
                promptText.contains("environment.requiresCubism"),
                "develop_turboism_plugin prompt must reference environment.requiresCubism");
    }

    @Test
    @SuppressWarnings("unchecked")
    void bundledPluginDevelopmentGuideMatchesPythonContractsAndAstRules() throws Exception {
        final String guide;
        try (InputStream stream = McpPluginDevelopmentGuideTest.class.getResourceAsStream(GUIDE_RESOURCE)) {
            assertNotNull(stream, "Bundled plugin-development.md resource must exist");
            guide = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        final Path repoRoot = resolveRepoRoot();

        // 1. Thread-affinity manifest contract (scripts/python-sdk-thread-affinity-manifest.json)
        final Path threadAffinityPath = repoRoot.resolve("scripts/python-sdk-thread-affinity-manifest.json");
        assertTrue(Files.isRegularFile(threadAffinityPath), "Expected " + threadAffinityPath);
        final Map<String, ?> threadAffinityDoc =
                Json.parseObject(Files.readString(threadAffinityPath, StandardCharsets.UTF_8));
        final List<Map<String, ?>> threadAffinityEntries = (List<Map<String, ?>>) threadAffinityDoc.get("entries");
        assertNotNull(threadAffinityEntries, "Thread affinity manifest must contain entries");
        assertFalse(threadAffinityEntries.isEmpty(), "Thread affinity manifest entries must not be empty");
        assertTrue(
                guide.contains("scripts/python-sdk-thread-affinity-manifest.json"),
                "Guide must reference scripts/python-sdk-thread-affinity-manifest.json");
        assertTrue(
                guide.contains("`FORBIDS_UI_THREAD`") && guide.contains("`UI_THREAD_EXEMPT`"),
                "Guide must document FORBIDS_UI_THREAD and UI_THREAD_EXEMPT thread affinity policies");
        for (final Map<String, ?> entry : threadAffinityEntries) {
            final String method = (String) entry.get("method");
            final String affinity = (String) entry.get("affinity");
            assertNotNull(method, "Thread affinity entry must specify method");
            final String snakeMethod = camelToSnake(method);
            assertTrue(
                    guide.contains("`" + snakeMethod + "`"),
                    "Guide must document " + affinity + " method " + method + " (`" + snakeMethod + "`)");
        }

        // 2. Python SDK root exports contract (sdk/api-contracts/python-current.json)
        final Path pythonContractPath = repoRoot.resolve("sdk/api-contracts/python-current.json");
        assertTrue(Files.isRegularFile(pythonContractPath), "Expected " + pythonContractPath);
        final Map<String, ?> pythonContractDoc =
                Json.parseObject(Files.readString(pythonContractPath, StandardCharsets.UTF_8));
        final Map<String, ?> modules = (Map<String, ?>) pythonContractDoc.get("modules");
        assertNotNull(modules, "python-current.json must contain modules");
        final Map<String, ?> rootModule = (Map<String, ?>) modules.get("turboism");
        assertNotNull(rootModule, "python-current.json must contain root turboism module");
        final List<String> rootExports = (List<String>) rootModule.get("exports");
        assertNotNull(rootExports, "Root turboism module must declare exports");
        for (final String keyExport : List.of(
                "ScriptCancelledError", "SdkFuture", "SdkInputStream", "SdkWritableStream", "ClosableSdkObject")) {
            assertTrue(
                    rootExports.contains(keyExport),
                    "Expected " + keyExport + " in sdk/api-contracts/python-current.json root exports");
            assertTrue(guide.contains("`" + keyExport + "`"), "Guide must document root export `" + keyExport + "`");
        }
        assertTrue(
                guide.contains("from turboism import ScriptCancelledError"),
                "Guide must document root package import from turboism import ScriptCancelledError");

        // 3. Static AST rules contract (scripts/python_sdk_template/python-ast-rules.json)
        final Path astRulesPath = repoRoot.resolve("scripts/python_sdk_template/python-ast-rules.json");
        assertTrue(Files.isRegularFile(astRulesPath), "Expected " + astRulesPath);
        final Map<String, ?> astRulesDoc = Json.parseObject(Files.readString(astRulesPath, StandardCharsets.UTF_8));
        final Map<String, ?> astRules = (Map<String, ?>) astRulesDoc.get("rules");
        assertNotNull(astRules, "python-ast-rules.json must contain rules section");
        final List<String> sensitiveFrameAttrs = (List<String>) astRules.get("sensitiveFrameAttrs");
        assertNotNull(sensitiveFrameAttrs, "python-ast-rules.json must declare sensitiveFrameAttrs");
        assertFalse(sensitiveFrameAttrs.isEmpty(), "sensitiveFrameAttrs must not be empty");
        for (final String ruleKey : List.of(
                "sensitiveFrameAttrs",
                "sensitiveDunderAttrs",
                "sysDynamicAttrs",
                "asyncioNetworkAttrs",
                "asyncioProcessAttrs")) {
            assertTrue(astRules.containsKey(ruleKey), "Expected rules." + ruleKey + " in python-ast-rules.json");
            assertTrue(guide.contains("`" + ruleKey + "`"), "Guide must document AST rule category `" + ruleKey + "`");
        }
        for (final String frameAttr : sensitiveFrameAttrs) {
            assertTrue(
                    guide.contains("`" + frameAttr + "`"),
                    "Guide must document sensitiveFrameAttrs entry `" + frameAttr + "`");
        }
        for (final String astSymbol : List.of(
                "__traceback__",
                "breakpoint",
                "inspect",
                "gc",
                "types",
                "sys._getframe",
                "operator.methodcaller",
                "glob",
                "configparser",
                "xml.etree.ElementTree.parse",
                "logging.FileHandler")) {
            assertTrue(
                    guide.contains("`" + astSymbol + "`"),
                    "Guide must document AST audited symbol `" + astSymbol + "`");
        }

        // 4. CLI manifest validation and plugin_cli.__all__ contracts
        assertTrue(
                guide.contains("`PLUGIN_RETIRED_ID`"),
                "Guide must document PLUGIN_RETIRED_ID validation error for retired plugin IDs");
        assertTrue(
                guide.contains("`PLUGIN_META_MISSING`"),
                "Guide must document PLUGIN_META_MISSING for missing schema v3+ category");
        assertTrue(
                guide.contains("`_resolve_requires_cubism`"),
                "Guide must document _resolve_requires_cubism alignment in turboism-plugin validate");
        assertTrue(
                guide.contains("turboism.plugin_cli.__all__") && guide.contains("__all__ = (\"main\",)"),
                "Guide must document narrowed turboism.plugin_cli.__all__ = (\"main\",) public export surface");
    }

    private static String camelToSnake(final String camelCase) {
        final StringBuilder sb = new StringBuilder(camelCase.length() + 4);
        for (int i = 0; i < camelCase.length(); i++) {
            final char c = camelCase.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0) {
                    sb.append('_');
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private static int resolveCatalogVerifierMaxArtifactMiB() throws Exception {
        final Path verifierSource = resolveRepoRoot()
                .resolve("runtime/src/main/java/dev/turboism/pluginmanagement/PluginCatalogVerifier.java");
        assertTrue(
                Files.isRegularFile(verifierSource),
                "Expected PluginCatalogVerifier.java at " + verifierSource.toAbsolutePath());
        final String source = Files.readString(verifierSource, StandardCharsets.UTF_8);
        final Matcher matcher = MAX_ARTIFACT_BYTES_PATTERN.matcher(source);
        assertTrue(matcher.find(), "Expected MAX_ARTIFACT_BYTES = <N>L * 1024L * 1024L constant in " + verifierSource);
        return Integer.parseInt(matcher.group(1));
    }

    private static Path resolveRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("settings.gradle.kts"))
                    && Files.isDirectory(current.resolve("plugins/mcp"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "Unable to locate repository root from " + Path.of("").toAbsolutePath());
    }
}
