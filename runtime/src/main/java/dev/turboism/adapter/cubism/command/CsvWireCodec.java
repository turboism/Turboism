package dev.turboism.adapter.cubism.command;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * RFC-4180 CSV reader and minimal-quoting writer matching Cubism Editor's native OpenCSV wire
 * format ({@code CSVWriter.writeAll(rows, false)}), supporting quoted multiline fields and both
 * {@code UTF-8} and {@code Shift_JIS} character encodings.
 */
final class CsvWireCodec {

    private CsvWireCodec() {}

    static byte[] encode(final List<String[]> rows, final Charset charset) {
        final StringBuilder out = new StringBuilder();
        for (final String[] row : rows) {
            if (row == null) continue;
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    out.append(',');
                }
                appendField(out, row[i] == null ? "" : row[i]);
            }
            out.append('\n');
        }
        return out.toString().getBytes(charset);
    }

    static List<String[]> read(final Path path, final Charset charset) throws IOException {
        final String text = Files.readString(path, charset);
        return parse(text);
    }

    static List<String[]> parse(final String rawText) {
        String text = rawText;
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        final List<String[]> rows = new ArrayList<>();
        final List<String> fields = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean fieldHasContent = false;

        final int len = text.length();
        for (int i = 0; i < len; i++) {
            final char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"' && current.isEmpty()) {
                inQuotes = true;
                fieldHasContent = true;
            } else if (c == ',') {
                fields.add(current.toString());
                current.setLength(0);
                fieldHasContent = true;
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < len && text.charAt(i + 1) == '\n') {
                    i++;
                }
                if (fieldHasContent || !fields.isEmpty() || !current.isEmpty()) {
                    fields.add(current.toString());
                    if (!isBlankRow(fields)) {
                        rows.add(fields.toArray(String[]::new));
                    }
                }
                fields.clear();
                current.setLength(0);
                fieldHasContent = false;
            } else {
                current.append(c);
                fieldHasContent = true;
            }
        }
        if (inQuotes) {
            throw new IllegalArgumentException("Unterminated quoted field in CSV input");
        }
        if (fieldHasContent || !fields.isEmpty() || !current.isEmpty()) {
            fields.add(current.toString());
            if (!isBlankRow(fields)) {
                rows.add(fields.toArray(String[]::new));
            }
        }
        return rows;
    }

    private static boolean isBlankRow(final List<String> fields) {
        return fields.size() == 1 && fields.get(0).isBlank();
    }

    private static void appendField(final StringBuilder out, final String value) {
        boolean needsQuotes = false;
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == ',' || c == '"' || c == '\n' || c == '\r') {
                needsQuotes = true;
                break;
            }
        }
        if (!needsQuotes) {
            out.append(value);
            return;
        }
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '"') {
                out.append("\"\"");
            } else {
                out.append(c);
            }
        }
        out.append('"');
    }
}
