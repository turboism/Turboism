package dev.turboism.plugin.mcp.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Decodes and saves PNG, JPEG, and WebP {@code ImageContent} blocks from MCP {@code tools/call}
 * responses into an output directory, replacing Base64 payloads with local file paths unless
 * inline mode is requested.
 */
final class McpCallImageSaver {

    private McpCallImageSaver() {}

    record ProcessedResult(Map<String, Object> result, List<String> savedPaths) {}

    static ProcessedResult processResult(
            final Map<String, Object> toolResult,
            final String toolName,
            final Path outDir,
            final boolean inlineImages,
            final Integer batchSequence)
            throws IOException {
        if (toolResult == null) {
            return new ProcessedResult(Map.of(), List.of());
        }
        if (inlineImages || !(toolResult.get("content") instanceof List<?> rawContent)) {
            return new ProcessedResult(toolResult, List.of());
        }
        boolean hasImage = false;
        for (final Object block : rawContent) {
            if (isImageBlock(block)) {
                hasImage = true;
                break;
            }
        }
        if (!hasImage) {
            return new ProcessedResult(toolResult, List.of());
        }

        final Path targetDir = (outDir == null ? Path.of("turboism-mcp-images") : outDir)
                .toAbsolutePath()
                .normalize();
        Files.createDirectories(targetDir);

        final String safeTool = sanitizeFileSegment(toolName);
        final ArrayList<Object> rewrittenContent = new ArrayList<>(rawContent.size());
        final ArrayList<String> savedPaths = new ArrayList<>();
        int imageIndex = 0;

        for (final Object block : rawContent) {
            if (!isImageBlock(block)) {
                rewrittenContent.add(block);
                continue;
            }
            final Map<String, Object> imgBlock = McpBridgeHelpCodec.asStringMap((Map<?, ?>) block);
            final String mimeType = McpBridgeHelpCodec.str(imgBlock.get("mimeType"));
            final String rawData = McpBridgeHelpCodec.str(imgBlock.get("data"));
            final byte[] decoded = decodeBase64Image(rawData);
            imageIndex++;
            final String extension = extensionForMimeType(mimeType);
            final String fileName = batchSequence != null
                    ? String.format(Locale.ROOT, "call-%03d-%s-%02d.%s", batchSequence, safeTool, imageIndex, extension)
                    : String.format(Locale.ROOT, "%s-%02d.%s", safeTool, imageIndex, extension);
            final Path savedFile = targetDir.resolve(fileName).toAbsolutePath().normalize();
            Files.write(savedFile, decoded);
            final String savedPathString = savedFile.toString();
            savedPaths.add(savedPathString);

            final LinkedHashMap<String, Object> rewrittenBlock = new LinkedHashMap<>();
            for (final Map.Entry<String, Object> entry : imgBlock.entrySet()) {
                if (!"data".equals(entry.getKey())) {
                    rewrittenBlock.put(entry.getKey(), entry.getValue());
                }
            }
            rewrittenBlock.put("path", savedPathString);
            rewrittenBlock.put("bytes", decoded.length);
            rewrittenContent.add(rewrittenBlock);
        }

        final LinkedHashMap<String, Object> rewrittenResult = new LinkedHashMap<>(toolResult);
        rewrittenResult.put("content", rewrittenContent);
        return new ProcessedResult(rewrittenResult, List.copyOf(savedPaths));
    }

    private static boolean isImageBlock(final Object block) {
        if (!(block instanceof Map<?, ?> map)) {
            return false;
        }
        return "image".equals(map.get("type")) && map.get("data") instanceof String;
    }

    private static byte[] decodeBase64Image(final String rawData) throws IOException {
        String payload = rawData == null ? "" : rawData.strip();
        final int commaIdx = payload.indexOf(',');
        if (payload.startsWith("data:") && commaIdx >= 0) {
            payload = payload.substring(commaIdx + 1).strip();
        }
        try {
            return Base64.getMimeDecoder().decode(payload);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid Base64 image data in MCP response: " + failure.getMessage(), failure);
        }
    }

    static String extensionForMimeType(final String mimeType) {
        if (mimeType == null || mimeType.isBlank()) {
            return "png";
        }
        final String normalized = mimeType.strip().toLowerCase(Locale.ROOT);
        final int semicolon = normalized.indexOf(';');
        final String base = semicolon >= 0 ? normalized.substring(0, semicolon).strip() : normalized;
        return switch (base) {
            case "image/png" -> "png";
            case "image/jpeg", "image/jpg" -> "jpg";
            case "image/webp" -> "webp";
            default -> "bin";
        };
    }

    private static String sanitizeFileSegment(final String toolName) {
        if (toolName == null || toolName.isBlank()) {
            return "image";
        }
        final StringBuilder sb = new StringBuilder(toolName.length());
        for (int i = 0; i < toolName.length(); i++) {
            final char c = toolName.charAt(i);
            if ((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.'
                    || c == '_'
                    || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        final String result = sb.toString();
        return result.isEmpty() || ".".equals(result) || "..".equals(result) ? "image" : result;
    }
}
