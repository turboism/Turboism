package dev.turboism.plugin.mcp.domain.session.document;

import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.command.EditorCsvModelIdsExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvModelIdsImportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import java.util.Map;
import java.util.Optional;

/** Parses MCP tool arguments for Cubism native CSV import/export file commands. */
public final class McpCsvOptionsParser {

    private McpCsvOptionsParser() {}

    static Optional<EditorFileCommandOptions> parse(EditorFileCommand command, Map<String, Object> args) {
        return switch (command) {
            case CSV_EXPORT_MODEL_IDS -> {
                boolean hasAny = args.containsKey("includeParts")
                        || args.containsKey("includeArtMeshes")
                        || args.containsKey("includeArtPaths")
                        || args.containsKey("includeWarpDeformers")
                        || args.containsKey("includeRotationDeformers")
                        || args.containsKey("includeGlues")
                        || args.containsKey("includeAliases")
                        || args.containsKey("encoding");
                if (!hasAny) {
                    yield Optional.empty();
                }
                var defaults = EditorCsvModelIdsExportOptions.defaults();
                var encoding = parseCsvEncoding(args, defaults.encoding());
                yield Optional.of(new EditorCsvModelIdsExportOptions(
                        booleanArg(args, "includeParts", defaults.includeParts()),
                        booleanArg(args, "includeArtMeshes", defaults.includeArtMeshes()),
                        booleanArg(args, "includeArtPaths", defaults.includeArtPaths()),
                        booleanArg(args, "includeWarpDeformers", defaults.includeWarpDeformers()),
                        booleanArg(args, "includeRotationDeformers", defaults.includeRotationDeformers()),
                        booleanArg(args, "includeGlues", defaults.includeGlues()),
                        booleanArg(args, "includeAliases", defaults.includeAliases()),
                        encoding));
            }
            case CSV_IMPORT_MODEL_IDS ->
                hasEncoding(args)
                        ? Optional.of(
                                new EditorCsvModelIdsImportOptions(parseCsvEncoding(args, EditorCsvEncoding.UTF_8)))
                        : Optional.empty();
            case CSV_EXPORT_MODEL_IDS_PARAMETER ->
                (hasEncoding(args) || args.containsKey("emptyGuid"))
                        ? Optional.of(new EditorCsvParameterExportOptions(
                                parseCsvEncoding(args, EditorCsvEncoding.UTF_8), booleanArg(args, "emptyGuid", false)))
                        : Optional.empty();
            case CSV_IMPORT_MODEL_IDS_PARAMETER ->
                (hasEncoding(args) || args.containsKey("replaceExisting"))
                        ? Optional.of(new EditorCsvParameterImportOptions(
                                parseCsvEncoding(args, EditorCsvEncoding.UTF_8),
                                booleanArg(args, "replaceExisting", false)))
                        : Optional.empty();
            default -> Optional.empty();
        };
    }

    private static boolean hasEncoding(Map<String, Object> args) {
        return args.containsKey("encoding") && args.get("encoding") != null;
    }

    private static EditorCsvEncoding parseCsvEncoding(Map<String, Object> args, EditorCsvEncoding fallback) {
        if (!hasEncoding(args)) {
            return fallback;
        }
        return EditorCsvEncoding.valueOf(((String) args.get("encoding")).trim());
    }

    private static boolean booleanArg(Map<String, Object> args, String key, boolean defaultVal) {
        Object value = args.get(key);
        return value instanceof Boolean b ? b : defaultVal;
    }
}
