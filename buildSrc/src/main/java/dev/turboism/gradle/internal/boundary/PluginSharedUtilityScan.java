package dev.turboism.gradle.internal.boundary;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared-utility adoption checks for non-shared first-party plugin Java sources.
 */
final class PluginSharedUtilityScan {

    private static final String PLUGINS_PREFIX = "plugins/";
    private static final String PLUGINS_SHARED_PREFIX = "plugins/shared/";
    private static final Pattern RAW_ESCAPE_KEY_STROKE =
            Pattern.compile("\\bKeyStroke\\s*\\.\\s*getKeyStroke\\s*\\(\\s*"
                    + "(?:(?:java\\s*\\.\\s*awt\\s*\\.\\s*event\\s*\\.\\s*)?KeyEvent\\s*\\.\\s*)?"
                    + "VK_ESCAPE\\b");
    private static final Pattern FILES_WALK_CALL = Pattern.compile("\\bFiles\\s*\\.\\s*walk\\s*\\(");
    private static final Pattern FILES_DELETE_CALL =
            Pattern.compile("\\bFiles\\s*(?:\\.|::)\\s*(?:delete|deleteIfExists)\\b");
    private static final Pattern ADD_AWT_EVENT_LISTENER_CALL = Pattern.compile("(?:\\.|::)\\s*addAWTEventListener\\b");
    private static final Pattern TYPE_DECLARATION_KEYWORD = Pattern.compile("\\b(?:class|interface|enum|record)\\b");

    private PluginSharedUtilityScan() {}

    static List<String> rawPluginEscapeKeyStrokes(JavaSourceScan.SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(PLUGINS_PREFIX) || path.startsWith(PLUGINS_SHARED_PREFIX)) {
            return List.of();
        }
        String source = JavaSourceScan.stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        Matcher match = RAW_ESCAPE_KEY_STROKE.matcher(source);
        while (match.find()) {
            long line = lineNumberAt(source, match.start());
            violations.add("Forbidden raw Escape KeyStroke binding in " + path + ":" + line
                    + ": use dev.turboism.plugin.swingutils.SwingDialogShortcuts");
        }
        return violations;
    }

    static List<String> rawPluginRecursiveDeletes(JavaSourceScan.SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(PLUGINS_PREFIX) || path.startsWith(PLUGINS_SHARED_PREFIX)) {
            return List.of();
        }
        String source = JavaSourceScan.stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        Matcher walkMatch = FILES_WALK_CALL.matcher(source);
        while (walkMatch.find()) {
            String scope = enclosingMemberBody(source, walkMatch.start());
            if (FILES_DELETE_CALL.matcher(scope).find()) {
                long line = lineNumberAt(source, walkMatch.start());
                violations.add("Forbidden raw Files.walk recursive delete in " + path + ":" + line
                        + ": use dev.turboism.plugin.ioutils.PluginRecursiveDeletes");
            }
        }
        return violations;
    }

    static List<String> rawPluginAwtEventListeners(JavaSourceScan.SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(PLUGINS_PREFIX)) {
            return List.of();
        }
        String source = JavaSourceScan.stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        Matcher match = ADD_AWT_EVENT_LISTENER_CALL.matcher(source);
        while (match.find()) {
            long line = lineNumberAt(source, match.start());
            violations.add("Forbidden global AWTEventListener registration in " + path + ":" + line
                    + ": use SDK events or runtime-managed capability services instead of Toolkit.addAWTEventListener");
        }
        return violations;
    }

    private static long lineNumberAt(String source, int offset) {
        return source.substring(0, offset).chars().filter(c -> c == '\n').count() + 1;
    }

    private static String enclosingMemberBody(String source, int offset) {
        List<Integer> openBraces = new ArrayList<>();
        List<Boolean> isTypeBody = new ArrayList<>();
        int lastDelimiter = 0;
        for (int index = 0; index < offset && index < source.length(); index++) {
            char character = source.charAt(index);
            if (character == '{') {
                String header = source.substring(lastDelimiter, index);
                int parenIndex = header.indexOf('(');
                String beforeParen = parenIndex >= 0 ? header.substring(0, parenIndex) : header;
                boolean typeDecl = TYPE_DECLARATION_KEYWORD.matcher(beforeParen).find();
                openBraces.add(index);
                isTypeBody.add(typeDecl);
                lastDelimiter = index + 1;
            } else if (character == '}') {
                if (!openBraces.isEmpty()) {
                    openBraces.remove(openBraces.size() - 1);
                    isTypeBody.remove(isTypeBody.size() - 1);
                }
                lastDelimiter = index + 1;
            } else if (character == ';') {
                lastDelimiter = index + 1;
            }
        }
        int memberBraceStart = -1;
        for (int i = openBraces.size() - 1; i >= 0; i--) {
            if (isTypeBody.get(i)) {
                break;
            }
            memberBraceStart = openBraces.get(i);
        }
        if (memberBraceStart < 0) {
            return source;
        }
        int depth = 0;
        for (int index = memberBraceStart; index < source.length(); index++) {
            char character = source.charAt(index);
            if (character == '{') {
                depth++;
            } else if (character == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(memberBraceStart, index + 1);
                }
            }
        }
        return source.substring(memberBraceStart);
    }
}
