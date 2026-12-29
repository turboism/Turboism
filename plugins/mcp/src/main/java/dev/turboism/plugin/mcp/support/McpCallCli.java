package dev.turboism.plugin.mcp.support;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Standalone one-shot and batch MCP CLI shipped inside the MCP plugin JAR.
 *
 * <p>Validates tool arguments locally against {@link McpJsonSchema} before sending any network
 * request, connects directly to the local Turboism Streamable HTTP endpoint using the same
 * instance discovery and {@code mcp.token} contract as {@code TurboismMcpBridge}, automatically
 * decodes and saves PNG/JPEG/WebP {@code ImageContent} blocks to {@code --out-dir}, and emits
 * structured JSON with semantic exit codes.</p>
 *
 * <p>Uses only {@code java.base}, {@code java.net.http}, and sibling {@code mcp.support} classes
 * so it runs directly from the plugin JAR on the bundled Cubism JRE without {@code sdk.jar}.</p>
 */
public final class McpCallCli {

    /** Exit code indicating all requested tool calls succeeded. */
    public static final int EXIT_OK = 0;

    /** Exit code indicating a tool execution or JSON-RPC business error. */
    public static final int EXIT_TOOL_ERROR = 1;

    /** Exit code indicating invalid CLI flags, unknown tool, malformed JSON, or schema validation failure. */
    public static final int EXIT_USAGE_ERROR = 2;

    /** Exit code indicating instance discovery, token authentication, HTTP transport, or SSE failure. */
    public static final int EXIT_CONNECTION_ERROR = 3;

    private static final long DEFAULT_REQUEST_TIMEOUT_MS = 300_000L;
    private static final long DEFAULT_DISCOVER_TIMEOUT_MS = 30_000L;

    private McpCallCli() {}

    /**
     * Standalone CLI entry point for invoking Turboism MCP tools from the plugin JAR or a
     * published thin launcher script.
     *
     * @param args CLI arguments
     */
    public static void main(final String[] args) {
        final PrintStream utf8Out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        final PrintStream utf8Err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        final int exitCode = execute(args, System.in, utf8Out, utf8Err, System.getenv());
        if (exitCode != EXIT_OK) {
            System.exit(exitCode);
        }
    }

    /**
     * Executes a CLI invocation using the bundled or specified help catalog and empty stdin.
     *
     * @param args raw CLI arguments
     * @param out stdout stream
     * @param err stderr stream
     * @return semantic exit code ({@link #EXIT_OK}, {@link #EXIT_TOOL_ERROR},
     *     {@link #EXIT_USAGE_ERROR}, or {@link #EXIT_CONNECTION_ERROR})
     */
    public static int execute(final String[] args, final PrintStream out, final PrintStream err) {
        return execute(args, InputStream.nullInputStream(), out, err, System.getenv());
    }

    /**
     * Executes a CLI invocation with explicit stdin and environment maps.
     *
     * @param args raw CLI arguments
     * @param in stdin stream (used for {@code --stdin} and {@code --batch-stdin})
     * @param out stdout stream
     * @param err stderr stream
     * @param env environment variable map
     * @return semantic exit code
     */
    public static int execute(
            final String[] args,
            final InputStream in,
            final PrintStream out,
            final PrintStream err,
            final Map<String, String> env) {
        return executeInternal(null, args, in, out, err, env);
    }

    /**
     * Executes a CLI invocation against an explicit tool schema map (primarily for tests and
     * embedded callers).
     *
     * @param toolSchemas map of canonical tool names to their JSON Schema maps
     * @param args raw CLI arguments
     * @param in stdin stream
     * @param out stdout stream
     * @param err stderr stream
     * @param env environment variable map
     * @return semantic exit code
     */
    public static int run(
            final Map<String, Map<String, Object>> toolSchemas,
            final String[] args,
            final InputStream in,
            final PrintStream out,
            final PrintStream err,
            final Map<String, String> env) {
        Objects.requireNonNull(toolSchemas, "toolSchemas");
        return executeInternal(McpCallArgBuilder.fromSchemas(toolSchemas), args, in, out, err, env);
    }

    private static int executeInternal(
            final McpCallArgBuilder.ToolCatalog injectedCatalog,
            final String[] args,
            final InputStream in,
            final PrintStream out,
            final PrintStream err,
            final Map<String, String> env) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");

        final ParsedCli parsed;
        try {
            parsed = parseCli(args, env);
        } catch (IllegalArgumentException failure) {
            emitError(out, "INVALID_ARGUMENTS", failure.getMessage());
            return EXIT_USAGE_ERROR;
        }

        if (parsed.help()) {
            printUsage(out);
            return EXIT_OK;
        }

        if (parsed.listInstances()) {
            if (parsed.stateDir() == null) {
                emitError(
                        out,
                        "INVALID_ARGUMENTS",
                        "--state-dir (or TURBOISM_MCP_STATE_DIR) is required for --list-instances");
                return EXIT_USAGE_ERROR;
            }
            out.println(McpCallTargetResolver.formatInstancesJson(
                    McpCallTargetResolver.discoverLiveInstancesWithFallback(parsed.stateDir())));
            return EXIT_OK;
        }

        final McpCallArgBuilder.ToolCatalog catalog;
        try {
            catalog = injectedCatalog != null
                    ? injectedCatalog
                    : McpCallArgBuilder.loadCatalog(parsed.catalogPath(), parsed.stateDir());
        } catch (IOException failure) {
            emitError(out, "CATALOG_UNAVAILABLE", failure.getMessage());
            return EXIT_USAGE_ERROR;
        }

        if (parsed.batchStdin()) {
            return runBatch(parsed, catalog, in, out, err);
        }

        if (parsed.toolName() == null || parsed.toolName().isBlank()) {
            emitError(out, "MISSING_TOOL", "Tool name is required (or pass --batch-stdin / --help)");
            return EXIT_USAGE_ERROR;
        }

        return runSingle(parsed, catalog, in, out, err);
    }

    private static int runSingle(
            final ParsedCli parsed,
            final McpCallArgBuilder.ToolCatalog catalog,
            final InputStream in,
            final PrintStream out,
            final PrintStream err) {
        final McpCallArgBuilder.ToolSpec spec = catalog.find(parsed.toolName());
        if (spec == null) {
            emitError(out, "UNKNOWN_TOOL", "Unknown MCP tool: " + parsed.toolName());
            return EXIT_USAGE_ERROR;
        }

        final Map<String, Object> arguments;
        try {
            final Map<String, Object> baseBody = readSingleBody(parsed, in);
            final List<McpCallArgBuilder.FlagArg> toolFlags =
                    parseToolFlags(parsed.rawToolTokens(), spec.inputSchema());
            arguments = McpCallArgBuilder.buildAndValidate(baseBody, toolFlags, spec.inputSchema());
        } catch (IllegalArgumentException | IOException failure) {
            emitError(out, "INVALID_ARGUMENTS", failure.getMessage());
            return EXIT_USAGE_ERROR;
        }

        final String wireToolName = parsed.portableNames() ? spec.portableName() : spec.canonicalName();
        try (McpCallHttpClient client = connect(parsed, err)) {
            final Map<String, Object> rpcResponse = client.callTool(wireToolName, arguments);
            return emitToolOutcome(rpcResponse, spec.canonicalName(), parsed, null, null, out);
        } catch (McpCallHttpClient.ConnectionException failure) {
            emitError(out, "CONNECTION_ERROR", failure.getMessage());
            return EXIT_CONNECTION_ERROR;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            emitError(out, "INTERRUPTED", "MCP call was interrupted");
            return EXIT_CONNECTION_ERROR;
        } catch (IOException failure) {
            emitError(out, "IO_ERROR", failure.getMessage());
            return EXIT_TOOL_ERROR;
        }
    }

    private static int runBatch(
            final ParsedCli parsed,
            final McpCallArgBuilder.ToolCatalog catalog,
            final InputStream in,
            final PrintStream out,
            final PrintStream err) {
        boolean hadUsageError = false;
        boolean hadToolError = false;
        boolean hadConnectionError = false;
        McpCallHttpClient client = null;
        int sequence = 0;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank()) {
                    continue;
                }
                sequence++;
                final Map<String, Object> entry;
                try {
                    entry = McpCallArgBuilder.parseJsonObject(line, "batch line " + sequence);
                } catch (IllegalArgumentException failure) {
                    hadUsageError = true;
                    emitBatchError(out, sequence, null, null, "INVALID_ARGUMENTS", failure.getMessage());
                    continue;
                }

                final Object requestId = entry.get("id");
                final String rawTool =
                        entry.get("tool") instanceof String t ? t : (entry.get("name") instanceof String n ? n : null);
                if (rawTool == null || rawTool.isBlank()) {
                    hadUsageError = true;
                    emitBatchError(
                            out,
                            sequence,
                            requestId,
                            null,
                            "INVALID_ARGUMENTS",
                            "Batch line " + sequence + " requires a non-blank 'tool' or 'name' field");
                    continue;
                }

                final McpCallArgBuilder.ToolSpec spec = catalog.find(rawTool);
                if (spec == null) {
                    hadUsageError = true;
                    emitBatchError(out, sequence, requestId, rawTool, "UNKNOWN_TOOL", "Unknown MCP tool: " + rawTool);
                    continue;
                }

                final Object rawArgs = entry.containsKey("arguments") ? entry.get("arguments") : entry.get("args");
                final Map<String, Object> arguments;
                if (rawArgs == null) {
                    arguments = Map.of();
                } else if (rawArgs instanceof Map<?, ?> argsMap) {
                    arguments = McpBridgeHelpCodec.asStringMap(argsMap);
                } else {
                    hadUsageError = true;
                    emitBatchError(
                            out,
                            sequence,
                            requestId,
                            spec.canonicalName(),
                            "INVALID_ARGUMENTS",
                            "Batch line " + sequence + " 'arguments' must be a JSON object");
                    continue;
                }

                try {
                    McpCallArgBuilder.validateArguments(arguments, spec.inputSchema());
                } catch (IllegalArgumentException failure) {
                    hadUsageError = true;
                    emitBatchError(
                            out, sequence, requestId, spec.canonicalName(), "INVALID_ARGUMENTS", failure.getMessage());
                    continue;
                }

                if (client == null) {
                    try {
                        client = connect(parsed, err);
                    } catch (McpCallHttpClient.ConnectionException failure) {
                        hadConnectionError = true;
                        emitBatchError(
                                out,
                                sequence,
                                requestId,
                                spec.canonicalName(),
                                "CONNECTION_ERROR",
                                failure.getMessage());
                        break;
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        hadConnectionError = true;
                        emitBatchError(
                                out,
                                sequence,
                                requestId,
                                spec.canonicalName(),
                                "INTERRUPTED",
                                "MCP batch call was interrupted");
                        break;
                    }
                }

                final String wireToolName = parsed.portableNames() ? spec.portableName() : spec.canonicalName();
                try {
                    final Map<String, Object> rpcResponse = client.callTool(wireToolName, arguments);
                    final int code =
                            emitToolOutcome(rpcResponse, spec.canonicalName(), parsed, sequence, requestId, out);
                    if (code != EXIT_OK) {
                        hadToolError = true;
                    }
                } catch (McpCallHttpClient.ConnectionException failure) {
                    hadConnectionError = true;
                    emitBatchError(
                            out, sequence, requestId, spec.canonicalName(), "CONNECTION_ERROR", failure.getMessage());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    hadConnectionError = true;
                    emitBatchError(
                            out,
                            sequence,
                            requestId,
                            spec.canonicalName(),
                            "INTERRUPTED",
                            "MCP batch call was interrupted");
                    break;
                } catch (IOException failure) {
                    hadToolError = true;
                    emitBatchError(out, sequence, requestId, spec.canonicalName(), "IO_ERROR", failure.getMessage());
                }
            }
        } catch (IOException failure) {
            emitError(out, "IO_ERROR", "Failed to read batch stdin: " + failure.getMessage());
            return EXIT_USAGE_ERROR;
        } finally {
            if (client != null) {
                client.close();
            }
        }

        if (hadConnectionError) {
            return EXIT_CONNECTION_ERROR;
        }
        if (hadToolError) {
            return EXIT_TOOL_ERROR;
        }
        if (hadUsageError) {
            return EXIT_USAGE_ERROR;
        }
        return EXIT_OK;
    }

    private static McpCallHttpClient connect(final ParsedCli parsed, final PrintStream notices)
            throws McpCallHttpClient.ConnectionException, InterruptedException {
        final String endpoint;
        try {
            if (parsed.selector().endpoint() != null) {
                endpoint = McpCallTargetResolver.validateLoopbackEndpoint(
                        parsed.selector().endpoint());
            } else {
                if (parsed.stateDir() == null) {
                    throw new McpCallHttpClient.ConnectionException(
                            "Either --endpoint or --state-dir (or TURBOISM_MCP_STATE_DIR) is required");
                }
                endpoint = McpCallTargetResolver.awaitEndpoint(
                        parsed.stateDir(), parsed.selector(), parsed.discoverTimeout(), notices);
            }
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw new McpCallHttpClient.ConnectionException(failure.getMessage(), failure);
        }

        String token = null;
        if (parsed.stateDir() != null) {
            try {
                token = McpCallTargetResolver.readToken(parsed.stateDir());
            } catch (IOException failure) {
                if (parsed.selector().endpoint() == null) {
                    throw new McpCallHttpClient.ConnectionException(failure.getMessage(), failure);
                }
            }
        }

        final McpCallHttpClient client = new McpCallHttpClient(
                endpoint,
                parsed.stateDir(),
                token,
                parsed.requestTimeout(),
                parsed.portableNames(),
                parsed.toolShape(),
                parsed.toolScope(),
                parsed.strictScope());
        try {
            client.initialize();
            return client;
        } catch (McpCallHttpClient.ConnectionException failure) {
            client.close();
            throw failure;
        } catch (IOException failure) {
            client.close();
            throw new McpCallHttpClient.ConnectionException(failure.getMessage(), failure);
        } catch (InterruptedException interrupted) {
            client.close();
            throw interrupted;
        }
    }

    private static int emitToolOutcome(
            final Map<String, Object> rpcResponse,
            final String toolName,
            final ParsedCli parsed,
            final Integer batchSequence,
            final Object batchId,
            final PrintStream out)
            throws IOException {
        if (rpcResponse.get("error") instanceof Map<?, ?> rawError) {
            final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
            if (batchSequence != null) {
                payload.put("index", batchSequence);
            }
            if (batchId != null) {
                payload.put("id", batchId);
            }
            payload.put("ok", false);
            payload.put("tool", toolName);
            payload.put("error", McpBridgeHelpCodec.asStringMap(rawError));
            out.println(McpBridgeHelpCodec.toJson(payload));
            return EXIT_TOOL_ERROR;
        }

        final Map<String, Object> rawResult =
                rpcResponse.get("result") instanceof Map<?, ?> map ? McpBridgeHelpCodec.asStringMap(map) : Map.of();
        final McpCallImageSaver.ProcessedResult processed = McpCallImageSaver.processResult(
                rawResult, toolName, parsed.outDir(), parsed.inlineImages(), batchSequence);
        final boolean isError = Boolean.TRUE.equals(processed.result().get("isError"));

        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        if (batchSequence != null) {
            payload.put("index", batchSequence);
        }
        if (batchId != null) {
            payload.put("id", batchId);
        }
        payload.put("ok", !isError);
        payload.put("tool", toolName);
        payload.put("result", processed.result());
        if (!processed.savedPaths().isEmpty()) {
            payload.put("images", processed.savedPaths());
        }
        out.println(McpBridgeHelpCodec.toJson(payload));
        return isError ? EXIT_TOOL_ERROR : EXIT_OK;
    }

    private static Map<String, Object> readSingleBody(final ParsedCli parsed, final InputStream in) throws IOException {
        if (parsed.bodyJson() != null && parsed.readStdin()) {
            throw new IllegalArgumentException("Specify either --body-json or --stdin, not both");
        }
        if (parsed.bodyJson() != null) {
            return McpCallArgBuilder.parseJsonObject(parsed.bodyJson(), "--body-json");
        }
        if (parsed.readStdin()) {
            final String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return McpCallArgBuilder.parseJsonObject(raw, "--stdin");
        }
        return new LinkedHashMap<>();
    }

    private static List<McpCallArgBuilder.FlagArg> parseToolFlags(
            final List<String> rawTokens, final Map<String, Object> inputSchema) {
        final ArrayList<McpCallArgBuilder.FlagArg> result = new ArrayList<>();
        for (int i = 0; i < rawTokens.size(); i++) {
            final String token = rawTokens.get(i);
            if (!token.startsWith("--") || token.length() <= 2) {
                throw new IllegalArgumentException("Unexpected argument: " + token);
            }
            final String body = token.substring(2);
            final int eq = body.indexOf('=');
            if (eq >= 0) {
                final String name = body.substring(0, eq).strip();
                final String value = body.substring(eq + 1);
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("Malformed flag: " + token);
                }
                result.add(new McpCallArgBuilder.FlagArg(name, value, false, false));
                continue;
            }
            if (body.startsWith("no-") && body.length() > 3) {
                final String positiveName = body.substring(3);
                if (McpCallArgBuilder.isBooleanProperty(positiveName, inputSchema)) {
                    result.add(new McpCallArgBuilder.FlagArg(positiveName, null, true, true));
                    continue;
                }
            }
            final boolean isBoolProp = McpCallArgBuilder.isBooleanProperty(body, inputSchema);
            final boolean hasNextValue =
                    i + 1 < rawTokens.size() && !rawTokens.get(i + 1).startsWith("--");
            if (isBoolProp) {
                if (hasNextValue) {
                    final String next = rawTokens.get(i + 1).strip().toLowerCase(Locale.ROOT);
                    if ("true".equals(next) || "false".equals(next)) {
                        result.add(new McpCallArgBuilder.FlagArg(body, rawTokens.get(++i), false, false));
                        continue;
                    }
                }
                result.add(new McpCallArgBuilder.FlagArg(body, null, true, false));
                continue;
            }
            if (i + 1 >= rawTokens.size()) {
                throw new IllegalArgumentException("--" + body + " requires a value");
            }
            result.add(new McpCallArgBuilder.FlagArg(body, rawTokens.get(++i), false, false));
        }
        return result;
    }

    private static ParsedCli parseCli(final String[] rawArgs, final Map<String, String> env) {
        if (rawArgs == null || rawArgs.length == 0) {
            return ParsedCli.helpOnly();
        }
        String toolName = null;
        boolean help = false;
        boolean listInstances = false;
        boolean readStdin = false;
        boolean batchStdin = false;
        boolean inlineImages = false;
        boolean portableNames = false;
        boolean strictScope = false;
        String toolShape = null;
        String toolScope = null;
        String instance = envValue(env, McpCallTargetResolver.ENV_INSTANCE);
        String project = envValue(env, McpCallTargetResolver.ENV_PROJECT);
        String endpoint = envValue(env, McpCallTargetResolver.ENV_ENDPOINT);
        String stateDirRaw = envValue(env, McpCallTargetResolver.ENV_STATE_DIR);
        String catalogRaw = null;
        String bodyJson = null;
        String outDirRaw = null;
        long requestTimeoutMs = DEFAULT_REQUEST_TIMEOUT_MS;
        long discoverTimeoutMs = DEFAULT_DISCOVER_TIMEOUT_MS;
        final ArrayList<String> toolTokens = new ArrayList<>();
        boolean afterSeparator = false;

        for (int i = 0; i < rawArgs.length; i++) {
            final String arg = rawArgs[i];
            if (arg == null) {
                continue;
            }
            if (afterSeparator) {
                toolTokens.add(arg);
                continue;
            }
            if ("--".equals(arg)) {
                afterSeparator = true;
                continue;
            }
            if ("--help".equals(arg) || "-h".equals(arg)) {
                help = true;
            } else if ("--list-instances".equals(arg)) {
                listInstances = true;
            } else if ("--instance".equals(arg)) {
                instance = requireNonBlank(arg, rawArgs, ++i);
            } else if (arg.startsWith("--instance=")) {
                instance = requireInlineNonBlank("--instance", arg.substring("--instance=".length()));
            } else if ("--project".equals(arg)) {
                project = requireNonBlank(arg, rawArgs, ++i);
            } else if (arg.startsWith("--project=")) {
                project = requireInlineNonBlank("--project", arg.substring("--project=".length()));
            } else if ("--endpoint".equals(arg)) {
                endpoint = requireNonBlank(arg, rawArgs, ++i);
            } else if (arg.startsWith("--endpoint=")) {
                endpoint = requireInlineNonBlank("--endpoint", arg.substring("--endpoint=".length()));
            } else if ("--state-dir".equals(arg)) {
                stateDirRaw = requireNonBlank(arg, rawArgs, ++i);
            } else if (arg.startsWith("--state-dir=")) {
                stateDirRaw = requireInlineNonBlank("--state-dir", arg.substring("--state-dir=".length()));
            } else if ("--catalog".equals(arg)) {
                catalogRaw = requireNonBlank(arg, rawArgs, ++i);
            } else if (arg.startsWith("--catalog=")) {
                catalogRaw = requireInlineNonBlank("--catalog", arg.substring("--catalog=".length()));
            } else if ("--body-json".equals(arg)) {
                bodyJson = requireValue(arg, rawArgs, ++i);
            } else if (arg.startsWith("--body-json=")) {
                bodyJson = arg.substring("--body-json=".length());
            } else if ("--stdin".equals(arg)) {
                readStdin = true;
            } else if ("--batch-stdin".equals(arg)) {
                batchStdin = true;
            } else if ("--out-dir".equals(arg)) {
                outDirRaw = requireNonBlank(arg, rawArgs, ++i);
            } else if (arg.startsWith("--out-dir=")) {
                outDirRaw = requireInlineNonBlank("--out-dir", arg.substring("--out-dir=".length()));
            } else if ("--inline-images".equals(arg)) {
                inlineImages = true;
            } else if ("--timeout-ms".equals(arg)) {
                requestTimeoutMs = parsePositiveLong("--timeout-ms", requireNonBlank(arg, rawArgs, ++i));
            } else if (arg.startsWith("--timeout-ms=")) {
                requestTimeoutMs = parsePositiveLong("--timeout-ms", arg.substring("--timeout-ms=".length()));
            } else if ("--discover-timeout-ms".equals(arg)) {
                discoverTimeoutMs = parseNonNegativeLong("--discover-timeout-ms", requireNonBlank(arg, rawArgs, ++i));
            } else if (arg.startsWith("--discover-timeout-ms=")) {
                discoverTimeoutMs =
                        parseNonNegativeLong("--discover-timeout-ms", arg.substring("--discover-timeout-ms=".length()));
            } else if ("--portable-tool-names".equals(arg)) {
                portableNames = true;
            } else if ("--tool-shape".equals(arg)) {
                toolShape = validateToolShape(requireNonBlank(arg, rawArgs, ++i));
            } else if (arg.startsWith("--tool-shape=")) {
                toolShape = validateToolShape(arg.substring("--tool-shape=".length()));
            } else if ("--tool-scope".equals(arg)) {
                toolScope = validateToolScope(requireNonBlank(arg, rawArgs, ++i));
            } else if (arg.startsWith("--tool-scope=")) {
                toolScope = validateToolScope(arg.substring("--tool-scope=".length()));
            } else if ("--strict-scope".equals(arg)) {
                strictScope = true;
            } else if (arg.startsWith("--strict-scope=")) {
                strictScope = parseStrictFlag(arg.substring("--strict-scope=".length()));
            } else if (arg.startsWith("--")) {
                toolTokens.add(arg);
                if (!arg.contains("=")
                        && i + 1 < rawArgs.length
                        && rawArgs[i + 1] != null
                        && !rawArgs[i + 1].startsWith("--")) {
                    toolTokens.add(rawArgs[++i]);
                }
            } else if (toolName == null && !arg.isBlank()) {
                toolName = arg.strip();
            } else if (!arg.isBlank()) {
                toolTokens.add(arg);
            }
        }

        if (batchStdin && readStdin) {
            throw new IllegalArgumentException("Specify either --stdin or --batch-stdin, not both");
        }
        if (batchStdin && toolName != null) {
            throw new IllegalArgumentException("Do not pass a positional tool name with --batch-stdin");
        }
        final String validatedEndpoint =
                endpoint == null ? null : McpCallTargetResolver.validateLoopbackEndpoint(endpoint);
        return new ParsedCli(
                toolName,
                help,
                listInstances,
                readStdin,
                batchStdin,
                inlineImages,
                portableNames,
                strictScope,
                toolShape,
                toolScope,
                stateDirRaw == null ? null : Path.of(stateDirRaw),
                catalogRaw == null ? null : Path.of(catalogRaw),
                bodyJson,
                outDirRaw == null ? null : Path.of(outDirRaw),
                Duration.ofMillis(requestTimeoutMs),
                Duration.ofMillis(discoverTimeoutMs),
                new McpCallTargetResolver.TargetSelector(validatedEndpoint, instance, project),
                List.copyOf(toolTokens));
    }

    private static void emitError(final PrintStream out, final String code, final String message) {
        final LinkedHashMap<String, Object> errObj = new LinkedHashMap<>();
        errObj.put("code", code);
        errObj.put("message", message == null ? code : message);
        final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
        root.put("ok", false);
        root.put("error", errObj);
        out.println(McpBridgeHelpCodec.toJson(root));
    }

    private static void emitBatchError(
            final PrintStream out,
            final int sequence,
            final Object requestId,
            final String toolName,
            final String code,
            final String message) {
        final LinkedHashMap<String, Object> errObj = new LinkedHashMap<>();
        errObj.put("code", code);
        errObj.put("message", message == null ? code : message);
        final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
        root.put("index", sequence);
        if (requestId != null) {
            root.put("id", requestId);
        }
        root.put("ok", false);
        if (toolName != null) {
            root.put("tool", toolName);
        }
        root.put("error", errObj);
        out.println(McpBridgeHelpCodec.toJson(root));
    }

    private static void printUsage(final PrintStream out) {
        out.println("Turboism MCP One-Shot CLI (dev.turboism.plugin.mcp.support.McpCallCli)");
        out.println("Usage:");
        out.println("  turboism-mcp-call <tool> [options] [--<param> <value> ...]");
        out.println("  turboism-mcp-call --batch-stdin [options]");
        out.println("  turboism-mcp-call --list-instances [--state-dir <dir>]");
        out.println();
        out.println("Options:");
        out.println("  --instance <id|pid>       Target a specific live Cubism instance");
        out.println("  --project <name|id|path>  Target the instance matching an active document");
        out.println("  --endpoint <url>          Connect directly to a loopback http://.../mcp endpoint");
        out.println("  --state-dir <dir>         MCP plugin state directory containing mcp.token & instances/");
        out.println("  --catalog <path>          Override help-catalog.json used for schema validation");
        out.println("  --body-json <json>        JSON object arguments payload");
        out.println("  --stdin                   Read JSON object arguments payload from stdin");
        out.println("  --batch-stdin             Execute JSONL calls from stdin over a single MCP session");
        out.println("  --out-dir <dir>           Directory for decoded PNG/JPEG/WebP ImageContent files");
        out.println("  --inline-images           Keep Base64 ImageContent inline instead of writing files");
        out.println("  --timeout-ms <ms>         HTTP request timeout in milliseconds (default 300000)");
        out.println("  --discover-timeout-ms <ms> Endpoint WatchService wait timeout (default 30000)");
        out.println();
        out.println("Exit codes: 0=ok, 1=tool error, 2=usage/schema error, 3=connection/auth error");
    }

    private static String envValue(final Map<String, String> env, final String key) {
        if (env == null) {
            return null;
        }
        final String value = env.get(key);
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String requireValue(final String flag, final String[] args, final int index) {
        if (index >= args.length || args[index] == null) {
            throw new IllegalArgumentException(flag + " requires a value");
        }
        return args[index];
    }

    private static String requireNonBlank(final String flag, final String[] args, final int index) {
        if (index >= args.length || args[index] == null || args[index].isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return args[index].strip();
    }

    private static String requireInlineNonBlank(final String flag, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return value.strip();
    }

    private static long parsePositiveLong(final String flag, final String value) {
        final long parsed;
        try {
            parsed = Long.parseLong(value.strip());
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(flag + " must be a positive integer: '" + value + "'", failure);
        }
        if (parsed <= 0L) {
            throw new IllegalArgumentException(flag + " must be > 0");
        }
        return parsed;
    }

    private static long parseNonNegativeLong(final String flag, final String value) {
        final long parsed;
        try {
            parsed = Long.parseLong(value.strip());
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(flag + " must be a non-negative integer: '" + value + "'", failure);
        }
        if (parsed < 0L) {
            throw new IllegalArgumentException(flag + " must be >= 0");
        }
        return parsed;
    }

    private static String validateToolShape(final String raw) {
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("minimal".equals(normalized) || "grouped".equals(normalized) || "flat".equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException(
                "Unsupported --tool-shape value: '" + raw.strip() + "' (expected minimal, grouped, or flat)");
    }

    private static String validateToolScope(final String raw) {
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("read_only".equals(normalized)
                || "modeling".equals(normalized)
                || "animation".equals(normalized)
                || "authoring".equals(normalized)
                || "all".equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException("Unsupported --tool-scope value: '"
                + raw.strip()
                + "' (expected read_only, modeling, animation, authoring, or all)");
    }

    private static boolean parseStrictFlag(final String raw) {
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw new IllegalArgumentException(
                "Unsupported --strict-scope value: '" + raw.strip() + "' (expected true or false)");
    }

    private record ParsedCli(
            String toolName,
            boolean help,
            boolean listInstances,
            boolean readStdin,
            boolean batchStdin,
            boolean inlineImages,
            boolean portableNames,
            boolean strictScope,
            String toolShape,
            String toolScope,
            Path stateDir,
            Path catalogPath,
            String bodyJson,
            Path outDir,
            Duration requestTimeout,
            Duration discoverTimeout,
            McpCallTargetResolver.TargetSelector selector,
            List<String> rawToolTokens) {

        static ParsedCli helpOnly() {
            return new ParsedCli(
                    null,
                    true,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    Duration.ofMillis(DEFAULT_REQUEST_TIMEOUT_MS),
                    Duration.ofMillis(DEFAULT_DISCOVER_TIMEOUT_MS),
                    McpCallTargetResolver.TargetSelector.NONE,
                    List.of());
        }
    }
}
