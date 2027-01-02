package dev.turboism.gradle.internal.boundary;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The source-level half of the SDK/plugin boundary: what a Java source file may not say.
 *
 * <p>Pure: a file already read from disk in, messages out. The caller owns the walk, the project
 * paths and the decision of which families apply to a module; this class owns the rule tables, the
 * lexer that decides what counts as code, and the message vocabulary. Each method returns its
 * violations in source order, so the gate's output order is the scan order.
 *
 * <p>Comment and string handling is load-bearing and is preserved verbatim: text inside a comment or
 * a string literal is not code, and {@code SwingUtilities.getWindowAncestor(} in a comment must stay
 * legal while {@code SwingUtilities . getWindowAncestor(} at a call site must not. The lexer keeps
 * newlines so line numbers in messages are the reader's line numbers.
 */
public final class JavaSourceScan {

    private static final String RUNTIME_MAIN = "runtime/src/main/";
    private static final String RUNTIME_JAVA = RUNTIME_MAIN + "java/dev/turboism/";
    private static final String RUNTIME_TOOLING = "runtime/src/tooling/";
    private static final String RUNTIME_ENV_PREFIX = RUNTIME_JAVA + "runtime/env/";
    private static final String CORE_IO_PREFIX = "core/io/src/main/java/dev/turboism/core/io/";
    private static final Pattern RAW_ATOMIC_MOVE = Pattern.compile("\\bStandardCopyOption\\s*\\.\\s*ATOMIC_MOVE\\b");
    private static final Pattern STATIC_IMPORT_ATOMIC_MOVE = Pattern.compile(
            "\\bimport\\s+static\\s+java\\s*\\.\\s*nio\\s*\\.\\s*file\\s*\\.\\s*StandardCopyOption\\s*\\.\\s*(?:ATOMIC_MOVE|\\*)\\s*;");
    private static final String BOOTSTRAP_JAVA = "bootstrap/src/main/java/";
    private static final String HOST_DOTTED_PREFIX = "com.live2d";
    private static final String HOST_RESOURCE_PREFIX = "com/live2d";
    private static final String JOGL_DOTTED_PREFIX = "com.jogamp";
    private static final String JOGL_RESOURCE_PREFIX = "com/jogamp";
    private static final Pattern JAVA_LITERAL = Pattern.compile("//[^\\r\\n]*|/\\*[\\s\\S]*?\\*/|'(?:\\\\.|[^'\\\\])*'|"
            + "(\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\")");
    private static final List<HostPolicyConstant> HOST_POLICY_CONSTANTS = List.of(new HostPolicyConstant(
            RUNTIME_JAVA + "internal/HostPackagePolicy.java", "CUBISM_RESOURCE_PREFIX", "com/live2d/"));

    /**
     * Rejects host lookup knowledge outside adapter, mapping and selector-contract packages, and
     * outside the runtime module entirely for the composition layer.
     *
     * <p>The composition layer may reach host classes only through an adapter type, so a host or JOGL
     * class name in a bootstrap source means the layering broke. The runtime rules keep their existing
     * Cubism-only scope: JOGL is an ordinary dependency of the render adapters.</p>
     *
     * @param file a source file already read from disk
     * @return one message per forbidden host-package literal, in source order
     */
    public static List<String> hostPackageLiterals(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (path.startsWith(BOOTSTRAP_JAVA)) {
            return bootstrapHostLiterals(file, path);
        }
        if (!path.startsWith(RUNTIME_MAIN)
                || path.startsWith(RUNTIME_JAVA + "adapter/")
                || path.startsWith(RUNTIME_JAVA + "mapping/")
                || path.startsWith(RUNTIME_JAVA + "automesh/host/")) {
            return List.of();
        }
        String source = String.join("\n", file.lines());
        Matcher tokens = JAVA_LITERAL.matcher(source);
        List<String> violations = new ArrayList<>();
        while (tokens.find()) {
            String literal = tokens.group(1);
            if (literal == null || (!literal.contains(HOST_DOTTED_PREFIX) && !literal.contains(HOST_RESOURCE_PREFIX))) {
                continue;
            }
            int lineStart = source.lastIndexOf('\n', tokens.start()) + 1;
            String declaration = source.substring(lineStart, tokens.start());
            boolean policyConstant = HOST_POLICY_CONSTANTS.stream()
                    .anyMatch(policy -> policy.path().equals(path)
                            && literal.equals("\"" + policy.value() + "\"")
                            && declaration.strip().equals("public static final String " + policy.name() + " =")
                            && source.startsWith(";", tokens.end()));
            if (!policyConstant) {
                long line = source.substring(0, tokens.start())
                                .chars()
                                .filter(c -> c == '\n')
                                .count()
                        + 1;
                violations.add("Forbidden runtime host-package literal in " + path + ":" + line
                        + ": move host access into adapter/ or mapping/");
            }
        }
        return violations;
    }

    /** Rejects every host and JOGL class name a bootstrap source states. */
    private static List<String> bootstrapHostLiterals(final SourceFile file, final String path) {
        String source = String.join("\n", file.lines());
        Matcher tokens = JAVA_LITERAL.matcher(source);
        List<String> violations = new ArrayList<>();
        while (tokens.find()) {
            String literal = tokens.group(1);
            if (literal == null || !namesHostClass(literal)) {
                continue;
            }
            long line = source.substring(0, tokens.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            violations.add("Forbidden bootstrap host-package literal in " + path + ":" + line
                    + ": name the class through a :runtime adapter type");
        }
        return violations;
    }

    private static boolean namesHostClass(final String literal) {
        return literal.contains(HOST_DOTTED_PREFIX)
                || literal.contains(HOST_RESOURCE_PREFIX)
                || literal.contains(JOGL_DOTTED_PREFIX)
                || literal.contains(JOGL_RESOURCE_PREFIX);
    }

    private record HostPolicyConstant(String path, String name, String value) {}

    private static final String INTERNAL_CONTRACT_NOTE = "internal management contracts are not a plugin API";

    private static final List<Rule> PACKAGE_DECLARATIONS = List.of(new Rule(
            Pattern.compile("^\\s*package\\s+dev\\.turboism\\.sdk\\.event\\.cubism\\s*;"),
            "Retired package dev.turboism.sdk.event.cubism must not be reintroduced "
                    + "(Cubism events live in dev.turboism.sdk.cubism.event)"));

    /*
     * Import rules are matched against the whole trimmed line, so a trailing comment changes the
     * outcome of the line as written; the patterns themselves keep their historical shape, where
     * `*` is a regex quantifier rather than a package wildcard.
     */
    private static final Pattern DISTRIBUTION_IMPORT =
            Pattern.compile("import (?:static\\s+)?dev\\.turboism\\.distribution(?:\\..*)?;");

    private static final List<Rule> RESTRICTED_IMPORTS = List.of(
            importRule("dev.turboism.*.internal.*", "SDK/public modules must not import runtime internal packages"),
            importRule("com.live2d.*", "SDK/plugins must not import Cubism internal packages (com.live2d)"),
            importRule("dev.turboism.core.parameter.*", "SDK/plugins must not import runtime parameter internals"),
            importRule("dev.turboism.core.mesh.*", "SDK/plugins must not import runtime mesh internals"),
            importRule("dev.turboism.core.psd.*", "SDK/plugins must not import runtime PSD internals"),
            importRule("dev.turboism.core.mirror.*", "SDK/plugins must not import runtime mirror internals"),
            importRule(
                    "dev.turboism.persistence.*",
                    "SDK/plugins must not import the runtime persistence kernel (:persistence-core)"),
            importRule(
                    "dev.turboism.compatibility.*",
                    "SDK/plugins must not import the compatibility admission policy (:compatibility-policy)"),
            importRule(
                    "dev.turboism.sdk.event.cubism.*",
                    "SDK/plugins must not import the retired dev.turboism.sdk.event.cubism package "
                            + "(Cubism events live in dev.turboism.sdk.cubism.event)"));

    private static final List<Rule> QUALIFIED_REFERENCES = List.of(
            new Rule(
                    Pattern.compile("(?<![\\w$])dev\\.turboism\\.[A-Za-z_$][\\w$]*\\.internal"
                            + "(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])"),
                    "SDK/public modules must not reference runtime internal packages"),
            new Rule(
                    Pattern.compile("(?<![\\w$])com\\.live2d(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])"),
                    "SDK/plugins must not reference Cubism internal packages (com.live2d)"),
            new Rule(
                    Pattern.compile("(?<![\\w$])dev\\.turboism\\.core\\.(?:parameter|mesh|psd|mirror)"
                            + "(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])"),
                    "SDK/plugins must not reference runtime core internals"),
            new Rule(
                    Pattern.compile("(?<![\\w$])dev\\.turboism\\.persistence(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])"),
                    "SDK/plugins must not reference the runtime persistence kernel (:persistence-core)"),
            new Rule(
                    Pattern.compile("(?<![\\w$])dev\\.turboism\\.compatibility(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])"),
                    "SDK/plugins must not reference the compatibility admission policy (:compatibility-policy)"),
            new Rule(
                    Pattern.compile("(?<![\\w$])dev\\.turboism\\.distribution(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])"),
                    "SDK/plugins must not reference distribution internals"));

    private static final Pattern INTERNAL_CONTRACT_REFERENCE =
            Pattern.compile("(?<![\\w$])dev\\.turboism\\.internal(?:\\.[A-Za-z_$][\\w$]*)+(?![\\w$])");

    /*
     * Runtime thread, JSON, and ZIP archive construction is owned by canonical factories. Every
     * other runtime source must call them, so thread ownership, daemon flags, shutdown order,
     * Jackson hardening, and strict ZIP structural validation stay reviewable in one place.
     *
     * Three reviewed host-artifact optimization classes are explicitly allowlisted for raw ZIP
     * access: ArchiveReadBridge (host model-open ZipInputStream fallback bridge),
     * LazyTriangulationEdgePreparation (trusted host/Kotlin bytecode inspection), and
     * TextureAtlasTriangleSetTransformer (trusted host JAR class lookup).
     */
    private static final String RUNTIME_EXEC_FACTORY = RUNTIME_JAVA + "runtime/exec/RuntimeThreads.java";
    private static final String RUNTIME_JSON_FACTORY = RUNTIME_JAVA + "runtime/json/RuntimeJson.java";
    private static final String RUNTIME_ZIP_OWNER =
            "core/io/src/main/java/dev/turboism/core/archive/StrictZipArchive.java";
    private static final Set<String> RUNTIME_ZIP_OWNERS = Set.of(
            RUNTIME_ZIP_OWNER,
            RUNTIME_JAVA + "adapter/cubism/optimization/modelopen/ArchiveReadBridge.java",
            RUNTIME_JAVA + "adapter/cubism/optimization/triangulation/LazyTriangulationEdgePreparation.java",
            RUNTIME_JAVA + "adapter/cubism/optimization/triangulation/TextureAtlasTriangleSetTransformer.java");

    private static final List<OwnedConstruction> OWNED_CONSTRUCTIONS = List.of(
            new OwnedConstruction(
                    Pattern.compile("\\bExecutors\\s*\\.\\s*new[A-Za-z]*\\s*\\("),
                    "Executors.new*",
                    Set.of(RUNTIME_EXEC_FACTORY),
                    "use RuntimeThreads so thread naming, daemon flags and rejection stay canonical"),
            new OwnedConstruction(
                    Pattern.compile("\\bnew\\s+ThreadPoolExecutor\\s*\\("),
                    "new ThreadPoolExecutor",
                    Set.of(RUNTIME_EXEC_FACTORY),
                    "use RuntimeThreads so thread naming, daemon flags and rejection stay canonical"),
            new OwnedConstruction(
                    Pattern.compile("\\bnew\\s+ScheduledThreadPoolExecutor\\s*\\("),
                    "new ScheduledThreadPoolExecutor",
                    Set.of(RUNTIME_EXEC_FACTORY),
                    "use RuntimeThreads so thread naming, daemon flags and rejection stay canonical"),
            new OwnedConstruction(
                    Pattern.compile("\\bnew\\s+ObjectMapper\\s*\\("),
                    "new ObjectMapper",
                    Set.of(RUNTIME_JSON_FACTORY),
                    "use RuntimeJson so Jackson hardening stays canonical"),
            new OwnedConstruction(
                    Pattern.compile("\\bJsonMapper\\s*\\.\\s*builder\\s*\\("),
                    "JsonMapper.builder()",
                    Set.of(RUNTIME_JSON_FACTORY),
                    "use RuntimeJson so Jackson hardening stays canonical"),
            new OwnedConstruction(
                    Pattern.compile("\\bnew\\s+(?:java\\s*\\.\\s*util\\s*\\.\\s*zip\\s*\\.\\s*)?ZipFile\\s*\\("),
                    "new ZipFile",
                    RUNTIME_ZIP_OWNERS,
                    "use StrictZipArchive so EOCD, CEN/LOC, CRC, and ratio checks stay canonical"),
            new OwnedConstruction(
                    Pattern.compile("\\bnew\\s+(?:java\\s*\\.\\s*util\\s*\\.\\s*zip\\s*\\.\\s*)?ZipInputStream\\s*\\("),
                    "new ZipInputStream",
                    RUNTIME_ZIP_OWNERS,
                    "use StrictZipArchive so EOCD, CEN/LOC, CRC, and ratio checks stay canonical"));

    /**
     * Rejects direct executor, {@code ObjectMapper}, and raw ZIP construction inside
     * {@code :runtime}.
     *
     * <p>Only {@code runtime/exec/RuntimeThreads.java} may build a thread pool, only
     * {@code runtime/json/RuntimeJson.java} may build a mapper, and only
     * {@code core/archive/StrictZipArchive.java} (plus the three explicitly allowlisted
     * host-artifact optimization classes) may construct {@code ZipFile} or {@code ZipInputStream}.
     * Comments and string literals are stripped first, so a Javadoc mention of
     * {@code new ObjectMapper()} or {@code new ZipFile(...)} stays legal while a real construction
     * does not.
     *
     * @param file a source file already read from disk
     * @return one message per construction, in source order
     */
    public static List<String> directRuntimeConstructions(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(RUNTIME_MAIN)) {
            return List.of();
        }
        String source = stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        for (OwnedConstruction construction : OWNED_CONSTRUCTIONS) {
            if (construction.owners().contains(path)) {
                continue;
            }
            Matcher match = construction.pattern().matcher(source);
            while (match.find()) {
                long line = source.substring(0, match.start())
                                .chars()
                                .filter(c -> c == '\n')
                                .count()
                        + 1;
                violations.add("Forbidden runtime construction '" + construction.token() + "' in " + path + ":" + line
                        + ": " + construction.message());
            }
        }
        return violations;
    }

    /**
     * Rejects direct {@code "os.name"} property reads inside {@code runtime/src/main/java} outside
     * {@code dev.turboism.runtime.env}.
     *
     * <p>Matches string literals in non-comment code so both direct
     * {@code System.getProperty("os.name", ...)} calls and constant indirections are caught while
     * Javadoc mentions remain legal.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden {@code os.name} literal, in source order
     */
    public static List<String> directOsNameReads(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(RUNTIME_JAVA) || path.startsWith(RUNTIME_ENV_PREFIX)) {
            return List.of();
        }
        String source = String.join("\n", file.lines());
        Matcher tokens = JAVA_LITERAL.matcher(source);
        List<String> violations = new ArrayList<>();
        while (tokens.find()) {
            String literal = tokens.group(1);
            if ("\"os.name\"".equals(literal)) {
                long line = source.substring(0, tokens.start())
                                .chars()
                                .filter(c -> c == '\n')
                                .count()
                        + 1;
                violations.add("Forbidden direct os.name read in " + path + ":" + line
                        + ": use dev.turboism.runtime.env.HostOperatingSystem");
            }
        }
        return violations;
    }

    /**
     * Rejects raw {@code StandardCopyOption.ATOMIC_MOVE} references inside
     * {@code runtime/src/main/java} and {@code runtime/src/tooling/java} outside
     * {@code dev.turboism.core.io}.
     *
     * <p>Comments and string literals are stripped first so Javadoc mentions remain legal.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden {@code ATOMIC_MOVE} reference, in source order
     */
    public static List<String> rawAtomicMoveCalls(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        boolean inRuntimeSources = path.startsWith(RUNTIME_MAIN) || path.startsWith(RUNTIME_TOOLING);
        if (!inRuntimeSources || path.startsWith(CORE_IO_PREFIX)) {
            return List.of();
        }
        String source = stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        Matcher staticMatch = STATIC_IMPORT_ATOMIC_MOVE.matcher(source);
        java.util.Set<Long> staticImportLines = new java.util.HashSet<>();
        while (staticMatch.find()) {
            long line = source.substring(0, staticMatch.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            staticImportLines.add(line);
            violations.add("Forbidden static import of StandardCopyOption.ATOMIC_MOVE in " + path + ":" + line
                    + ": route atomic file replacement through dev.turboism.core.io.DurableFile or AtomicMoves");
        }
        Matcher rawMatch = RAW_ATOMIC_MOVE.matcher(source);
        while (rawMatch.find()) {
            long line = source.substring(0, rawMatch.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            if (staticImportLines.contains(line)) {
                continue;
            }
            violations.add("Forbidden raw StandardCopyOption.ATOMIC_MOVE in " + path + ":" + line
                    + ": route atomic file replacement through dev.turboism.core.io.DurableFile or AtomicMoves");
        }
        return violations;
    }

    private static final String RUNTIME_ADAPTER_BYTECODE = RUNTIME_JAVA + "adapter/bytecode/AdapterBytecode.java";
    private static final Pattern EXTENDS_CLASS_WRITER =
            Pattern.compile("\\bextends\\s+(?:org\\s*\\.\\s*objectweb\\s*\\.\\s*asm\\s*\\.\\s*)?ClassWriter\\b");
    private static final Pattern NEW_CLASS_WRITER =
            Pattern.compile("\\bnew\\s+(?:org\\s*\\.\\s*objectweb\\s*\\.\\s*asm\\s*\\.\\s*)?ClassWriter\\s*\\(");
    private static final Pattern NEW_CLASS_READER =
            Pattern.compile("\\bnew\\s+(?:org\\s*\\.\\s*objectweb\\s*\\.\\s*asm\\s*\\.\\s*)?ClassReader\\s*\\(");
    private static final Pattern GET_COMMON_SUPER_CLASS = Pattern.compile("\\bgetCommonSuperClass\\s*\\(");
    private static final String CLASS_WRITER_BOUNDARY_NOTE =
            "route ClassReader/ClassWriter construction and getCommonSuperClass resolvers through AdapterBytecode";

    /**
     * Rejects direct {@code ClassReader} and {@code ClassWriter} construction, custom
     * {@code ClassWriter} subclasses, and {@code getCommonSuperClass} overrides anywhere in
     * {@code :runtime} main sources except {@code AdapterBytecode.java}.
     *
     * <p>Comments and string literals are stripped first so Javadoc mentions do not fail the check.
     *
     * @param file a source file already read from disk
     * @return one message per violation, in scan order
     */
    public static List<String> runtimeClassWriterBoundaries(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(RUNTIME_MAIN) || RUNTIME_ADAPTER_BYTECODE.equals(path)) {
            return List.of();
        }
        String source = stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        Matcher extendsMatch = EXTENDS_CLASS_WRITER.matcher(source);
        while (extendsMatch.find()) {
            long line = source.substring(0, extendsMatch.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            violations.add("Runtime bytecode boundary violation in " + path + ":" + line
                    + ": forbidden 'extends ClassWriter' (" + CLASS_WRITER_BOUNDARY_NOTE + ")");
        }
        Matcher newWriterMatch = NEW_CLASS_WRITER.matcher(source);
        while (newWriterMatch.find()) {
            long line = source.substring(0, newWriterMatch.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            if (isAnonymousClassBody(source, newWriterMatch.end())) {
                violations.add("Runtime bytecode boundary violation in " + path + ":" + line
                        + ": forbidden anonymous 'new ClassWriter(...) {' subclass ("
                        + CLASS_WRITER_BOUNDARY_NOTE + ")");
            } else {
                violations.add("Runtime bytecode boundary violation in " + path + ":" + line
                        + ": forbidden direct 'new ClassWriter(...)' (" + CLASS_WRITER_BOUNDARY_NOTE + ")");
            }
        }
        Matcher newReaderMatch = NEW_CLASS_READER.matcher(source);
        while (newReaderMatch.find()) {
            long line = source.substring(0, newReaderMatch.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            violations.add("Runtime bytecode boundary violation in " + path + ":" + line
                    + ": forbidden direct 'new ClassReader(...)' (" + CLASS_WRITER_BOUNDARY_NOTE + ")");
        }
        Matcher commonSuperMatch = GET_COMMON_SUPER_CLASS.matcher(source);
        while (commonSuperMatch.find()) {
            long line = source.substring(0, commonSuperMatch.start())
                            .chars()
                            .filter(c -> c == '\n')
                            .count()
                    + 1;
            violations.add("Runtime bytecode boundary violation in " + path + ":" + line
                    + ": forbidden 'getCommonSuperClass' override (" + CLASS_WRITER_BOUNDARY_NOTE + ")");
        }
        return violations;
    }

    private static boolean isAnonymousClassBody(String source, int argumentsStart) {
        int parenDepth = 1;
        int index = argumentsStart;
        while (index < source.length() && parenDepth > 0) {
            char character = source.charAt(index);
            if (character == '(') {
                parenDepth++;
            } else if (character == ')') {
                parenDepth--;
            }
            index++;
        }
        if (parenDepth != 0) {
            return false;
        }
        while (index < source.length() && Character.isWhitespace(source.charAt(index))) {
            index++;
        }
        return index < source.length() && source.charAt(index) == '{';
    }

    /** A construction form only one canonical factory may use. */
    private record OwnedConstruction(Pattern pattern, String token, Set<String> owners, String message) {}

    private static final Pattern COMPLETABLE_FUTURE_ASYNC_CALL =
            Pattern.compile("\\bCompletableFuture\\s*\\.\\s*(?:<[^>]*>\\s*)?(supplyAsync|runAsync)\\s*\\(");
    private static final Pattern FORK_JOIN_COMMON_POOL_CALL =
            Pattern.compile("\\bForkJoinPool\\s*\\.\\s*commonPool\\s*\\(\\s*\\)");
    private static final Pattern STATIC_IMPORT_FORK_JOIN_COMMON_POOL = Pattern.compile(
            "\\bimport\\s+static\\s+java\\s*\\.\\s*util\\s*\\.\\s*concurrent\\s*\\.\\s*ForkJoinPool\\s*\\.\\s*(?:commonPool|\\*)\\s*;");
    private static final String COMMON_POOL_NOTE =
            "pass an explicit bounded executor instead of relying on ForkJoinPool.commonPool()";
    private static final String RUNTIME_EDT_DISPATCH_OWNER = RUNTIME_JAVA + "ui/host/EdtDispatch.java";
    private static final Pattern RAW_EDT_DISPATCH_CALL =
            Pattern.compile("\\b(SwingUtilities|EventQueue)\\s*\\.\\s*(invokeLater|invokeAndWait)\\s*\\(");
    private static final Pattern STATIC_IMPORT_RAW_EDT_DISPATCH = Pattern.compile(
            "\\bimport\\s+static\\s+(?:javax\\s*\\.\\s*swing\\s*\\.\\s*SwingUtilities|java\\s*\\.\\s*awt\\s*\\.\\s*EventQueue)"
                    + "\\s*\\.\\s*(?:invokeLater|invokeAndWait|\\*)\\s*;");
    private static final String RAW_EDT_DISPATCH_NOTE =
            "route EDT dispatch through EdtDispatch.post / EdtDispatch.postDeferred / EdtDispatch.call instead of raw SwingUtilities/EventQueue";

    private static final List<TokenRule> HOST_UI_TRAVERSAL = List.of(
            new TokenRule(
                    "SwingUtilities.getWindowAncestor(",
                    Pattern.compile("SwingUtilities\\s*\\.\\s*getWindowAncestor\\s*\\(")),
            new TokenRule("SwingUtilities.getRoot(", Pattern.compile("SwingUtilities\\s*\\.\\s*getRoot\\s*\\(")),
            new TokenRule(".getTopLevelAncestor()", Pattern.compile("\\.\\s*getTopLevelAncestor\\s*\\(\\s*\\)")));

    private static final Pattern PACKAGE_DECLARATION_STATEMENT = Pattern.compile("\\bpackage\\s+[^;]+;");
    private static final Pattern RUNTIME_PACKAGE_REFERENCE = Pattern.compile(
            "(?<![\\w$.])((?:dev\\s*\\.\\s*turboism|org\\s*\\.\\s*objectweb\\s*\\.\\s*asm|java\\s*\\.\\s*lang\\s*\\.\\s*instrument)"
                    + "(?:\\s*\\.\\s*(?:[A-Za-z_$][\\w$]*|\\*))+)");
    private static final Pattern BOOTSTRAP_PACKAGE_REFERENCE = Pattern.compile(
            "(?<![\\w$.])(dev\\s*\\.\\s*turboism\\s*\\.\\s*bootstrap(?:\\s*\\.\\s*(?:[A-Za-z_$][\\w$]*|\\*))+)");

    private JavaSourceScan() {}

    /**
     * A source file already read by the caller; {@code relativePath} is what messages name.
     *
     * @param relativePath project-relative file path reported in diagnostics
     * @param lines source lines of the file in order
     */
    public record SourceFile(String relativePath, List<String> lines) {}

    /**
     * A qualified package/type reference extracted from comment- and string-stripped Java source.
     *
     * @param lineNumber 1-based line number where the reference starts
     * @param target normalized whitespace-free dotted package or type reference
     */
    public record QualifiedReference(int lineNumber, String target) {}

    /**
     * Extracts every {@code dev.turboism.*}, {@code org.objectweb.asm.*}, and
     * {@code java.lang.instrument.*} reference from both {@code import} statements and inline code,
     * after stripping comments, string/char literals, and {@code package} declarations.
     *
     * @param file a source file already read from disk
     * @return all extracted references in source order with 1-based line numbers
     */
    public static List<QualifiedReference> runtimePackageReferences(SourceFile file) {
        return extractQualifiedReferences(file, RUNTIME_PACKAGE_REFERENCE);
    }

    /**
     * Extracts every {@code dev.turboism.bootstrap.*} reference from both {@code import} statements
     * (including {@code import static}) and inline fully-qualified code references, after stripping
     * comments, string/char literals, and {@code package} declarations.
     *
     * @param file a source file already read from disk
     * @return all extracted references in source order with 1-based line numbers
     */
    public static List<QualifiedReference> bootstrapPackageReferences(SourceFile file) {
        return extractQualifiedReferences(file, BOOTSTRAP_PACKAGE_REFERENCE);
    }

    private static List<QualifiedReference> extractQualifiedReferences(SourceFile file, Pattern pattern) {
        String stripped = blankPackageDeclarations(stripCommentsAndStrings(String.join("\n", file.lines())));
        List<QualifiedReference> references = new ArrayList<>();
        Matcher match = pattern.matcher(stripped);
        int lineNumber = 1;
        int cursor = 0;
        while (match.find()) {
            int start = match.start(1);
            for (int index = cursor; index < start; index++) {
                if (stripped.charAt(index) == '\n') {
                    lineNumber++;
                }
            }
            cursor = start;
            String normalized = match.group(1).replaceAll("\\s+", "");
            references.add(new QualifiedReference(lineNumber, normalized));
        }
        return references;
    }

    /**
     * Reports whether a normalized qualified reference targets ASM or {@code java.lang.instrument}.
     *
     * @param target normalized dotted target returned by {@link #runtimePackageReferences(SourceFile)}
     * @return {@code true} when {@code target} belongs to ASM or {@code java.lang.instrument}
     */
    public static boolean isBytecodeReference(String target) {
        return target.startsWith("org.objectweb.asm.") || target.startsWith("java.lang.instrument.");
    }

    private static String blankPackageDeclarations(String strippedSource) {
        Matcher matcher = PACKAGE_DECLARATION_STATEMENT.matcher(strippedSource);
        if (!matcher.find()) {
            return strippedSource;
        }
        StringBuilder output = new StringBuilder(strippedSource);
        do {
            for (int index = matcher.start(); index < matcher.end(); index++) {
                if (output.charAt(index) != '\n') {
                    output.setCharAt(index, ' ');
                }
            }
        } while (matcher.find());
        return output.toString();
    }

    /**
     * A retired package declaration. Applies to every scanned source, whoever owns it: the package
     * is gone from the SDK and must not come back through a copied file.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden package declaration, in source order
     */
    public static List<String> forbiddenPackageDeclarations(SourceFile file) {
        List<String> violations = new ArrayList<>();
        for (String line : file.lines()) {
            for (Rule rule : PACKAGE_DECLARATIONS) {
                if (rule.pattern().matcher(line).find()) {
                    violations.add(file.relativePath() + ": " + rule.message());
                }
            }
        }
        return violations;
    }

    /**
     * Import declarations the SDK and plugins may not carry, one message per hit, in line order.
     *
     * <p>The distribution import is reported separately from the table so its message stays
     * distinct from the "forbidden import" family it is also a member of.
     *
     * @param file a source file already read from disk
     * @return one message per restricted import, in line order
     */
    public static List<String> restrictedImports(SourceFile file) {
        List<String> violations = new ArrayList<>();
        List<String> lines = file.lines();
        for (int index = 0; index < lines.size(); index++) {
            String trimmed = lines.get(index).strip();
            int lineNumber = index + 1;
            if (DISTRIBUTION_IMPORT.matcher(trimmed).matches()) {
                violations.add("Forbidden distribution import in " + file.relativePath() + ":" + lineNumber);
            }
            for (Rule rule : RESTRICTED_IMPORTS) {
                if (rule.pattern().matcher(trimmed).matches()) {
                    violations.add(
                            "Forbidden import in " + file.relativePath() + ":" + lineNumber + ": " + rule.message());
                }
            }
        }
        return violations;
    }

    /**
     * Fully-qualified references to internals, at most one message per rule.
     *
     * <p>Non-static imports are filtered out, but {@code import static} lines must stay: they can
     * smuggle a forbidden reference past both this scan and the restricted-import regex.
     *
     * @param file a source file already read from disk
     * @return one message per matched internal-reference rule
     */
    public static List<String> qualifiedReferences(SourceFile file) {
        String source = stripCommentsAndStrings(String.join(
                "\n",
                file.lines().stream()
                        .filter(line -> {
                            String trimmed = line.stripLeading();
                            return !(trimmed.startsWith("import ") && !trimmed.startsWith("import static "));
                        })
                        .toList()));
        List<String> violations = new ArrayList<>();
        for (Rule rule : QUALIFIED_REFERENCES) {
            Matcher match = rule.pattern().matcher(source);
            if (match.find()) {
                violations.add("Forbidden fully-qualified reference '" + match.group() + "' in " + file.relativePath()
                        + ": " + rule.message());
            }
        }
        return violations;
    }

    /**
     * References to {@code dev.turboism.internal.*}, the composition-internal management contracts:
     * the SDK and ordinary plugins must never import or reference them, so built-in-only services
     * cannot leak through the plugin surface. The framework shell lives in {@code :runtime} and
     * needs no plugin exception.
     *
     * <p>Import lines are reported by line number; every other occurrence, including one inside an
     * {@code import static} line, is reported as a reference.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden internal-contract import or reference
     */
    public static List<String> internalContractReferences(SourceFile file) {
        List<String> violations = new ArrayList<>();
        List<String> lines = file.lines();
        for (int index = 0; index < lines.size(); index++) {
            String trimmed = lines.get(index).strip();
            if (trimmed.startsWith("import ") || trimmed.startsWith("import static ")) {
                String imported = trimmed.substring("import ".length());
                if (imported.startsWith("static ")) {
                    imported = imported.substring("static ".length());
                }
                if (imported.endsWith(";")) {
                    imported = imported.substring(0, imported.length() - 1);
                }
                if (imported.strip().startsWith("dev.turboism.internal.")) {
                    violations.add("Forbidden internal-contract import in " + file.relativePath() + ":" + (index + 1)
                            + ": " + INTERNAL_CONTRACT_NOTE);
                }
            }
        }
        String source = stripCommentsAndStrings(String.join(
                "\n",
                lines.stream()
                        .filter(line -> !line.stripLeading().startsWith("import "))
                        .toList()));
        Matcher references = INTERNAL_CONTRACT_REFERENCE.matcher(source);
        while (references.find()) {
            violations.add("Forbidden internal-contract reference '" + references.group() + "' in "
                    + file.relativePath() + ": " + INTERNAL_CONTRACT_NOTE);
        }
        return violations;
    }

    /**
     * Rejects single-argument {@code CompletableFuture.supplyAsync} / {@code runAsync} calls and
     * direct {@code ForkJoinPool.commonPool()} usage.
     *
     * <p>Strips comments and string literals before balancing call delimiters so nested commas
     * inside lambdas, method calls, or array initializers do not mask missing executor arguments.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden commonPool call, in source order
     */
    public static List<String> commonPoolAsyncCalls(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        String source = stripCommentsAndStrings(String.join("\n", file.lines()));
        List<IndexedViolation> violations = new ArrayList<>();
        Matcher match = COMPLETABLE_FUTURE_ASYNC_CALL.matcher(source);
        while (match.find()) {
            if (isSingleArgumentCall(source, match.end())) {
                long line = lineNumberAt(source, match.start());
                violations.add(new IndexedViolation(
                        match.start(),
                        "Forbidden commonPool call 'CompletableFuture." + match.group(1) + "(...)' in " + path + ":"
                                + line + ": " + COMMON_POOL_NOTE));
            }
        }
        Matcher commonPool = FORK_JOIN_COMMON_POOL_CALL.matcher(source);
        while (commonPool.find()) {
            long line = lineNumberAt(source, commonPool.start());
            violations.add(new IndexedViolation(
                    commonPool.start(),
                    "Forbidden commonPool call 'ForkJoinPool.commonPool()' in " + path + ":" + line + ": "
                            + COMMON_POOL_NOTE));
        }
        Matcher staticImport = STATIC_IMPORT_FORK_JOIN_COMMON_POOL.matcher(source);
        while (staticImport.find()) {
            long line = lineNumberAt(source, staticImport.start());
            violations.add(new IndexedViolation(
                    staticImport.start(),
                    "Forbidden commonPool static import 'ForkJoinPool.commonPool' in " + path + ":" + line + ": "
                            + COMMON_POOL_NOTE));
        }
        violations.sort(java.util.Comparator.comparingInt(IndexedViolation::offset));
        return violations.stream().map(IndexedViolation::message).toList();
    }

    /**
     * Rejects raw {@code SwingUtilities.invokeLater/invokeAndWait} and
     * {@code EventQueue.invokeLater/invokeAndWait} calls in {@code :runtime} production sources
     * outside {@code dev.turboism.ui.host.EdtDispatch}.
     *
     * @param file a source file already read from disk
     * @return one message per raw EDT dispatch call, in source order
     */
    public static List<String> rawEdtDispatchCalls(SourceFile file) {
        String path = file.relativePath().replace('\\', '/');
        if (!path.startsWith(RUNTIME_MAIN) || path.equals(RUNTIME_EDT_DISPATCH_OWNER)) {
            return List.of();
        }
        String source = stripCommentsAndStrings(String.join("\n", file.lines()));
        List<IndexedViolation> violations = new ArrayList<>();
        Matcher call = RAW_EDT_DISPATCH_CALL.matcher(source);
        while (call.find()) {
            long line = lineNumberAt(source, call.start());
            violations.add(new IndexedViolation(
                    call.start(),
                    "Forbidden raw EDT dispatch '" + call.group(1) + "." + call.group(2) + "(...)' in " + path + ":"
                            + line + ": " + RAW_EDT_DISPATCH_NOTE));
        }
        Matcher staticImport = STATIC_IMPORT_RAW_EDT_DISPATCH.matcher(source);
        while (staticImport.find()) {
            long line = lineNumberAt(source, staticImport.start());
            violations.add(new IndexedViolation(
                    staticImport.start(),
                    "Forbidden raw EDT dispatch static import in " + path + ":" + line + ": " + RAW_EDT_DISPATCH_NOTE));
        }
        violations.sort(java.util.Comparator.comparingInt(IndexedViolation::offset));
        return violations.stream().map(IndexedViolation::message).toList();
    }

    private static long lineNumberAt(String source, int offset) {
        return source.substring(0, offset).chars().filter(c -> c == '\n').count() + 1;
    }

    private record IndexedViolation(int offset, String message) {}

    private static boolean isSingleArgumentCall(String source, int argumentsStart) {
        int parenDepth = 1;
        int braceDepth = 0;
        int bracketDepth = 0;
        boolean hasContent = false;
        for (int index = argumentsStart; index < source.length(); index++) {
            char character = source.charAt(index);
            switch (character) {
                case '(' -> {
                    parenDepth++;
                    hasContent = true;
                }
                case ')' -> {
                    parenDepth--;
                    if (parenDepth == 0) {
                        return hasContent;
                    }
                }
                case '{' -> {
                    braceDepth++;
                    hasContent = true;
                }
                case '}' -> {
                    if (braceDepth > 0) {
                        braceDepth--;
                    }
                    hasContent = true;
                }
                case '[' -> {
                    bracketDepth++;
                    hasContent = true;
                }
                case ']' -> {
                    if (bracketDepth > 0) {
                        bracketDepth--;
                    }
                    hasContent = true;
                }
                case ',' -> {
                    if (parenDepth == 1 && braceDepth == 0 && bracketDepth == 0) {
                        return false;
                    }
                    hasContent = true;
                }
                default -> {
                    if (!Character.isWhitespace(character)) {
                        hasContent = true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Plugin-owned external Swing views discovering or mutating host UI trees.
     *
     * <p>Comments and string literals are stripped first: the tokens only matter as executed calls,
     * and whitespace-tolerant matching covers {@code SwingUtilities .} call-site variants.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden host-UI traversal token found
     */
    public static List<String> hostUiTraversal(SourceFile file) {
        String source = stripCommentsAndStrings(String.join("\n", file.lines()));
        List<String> violations = new ArrayList<>();
        for (TokenRule rule : HOST_UI_TRAVERSAL) {
            if (rule.pattern().matcher(source).find()) {
                violations.add("Plugin-owned external Swing views must not discover or mutate host UI trees; "
                        + "forbidden token '" + rule.token() + "' in " + file.relativePath());
            }
        }
        return violations;
    }

    /**
     * Rejects hand-written {@code KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, ...)} bindings in
     * non-shared first-party plugin sources so plugins reuse {@code SwingDialogShortcuts}.
     *
     * <p>Comments and string literals are stripped first, {@code plugins/shared/} is exempt, and
     * IME-aware {@code KeyListener} checks such as {@code event.getKeyCode() == KeyEvent.VK_ESCAPE}
     * are not matched.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden raw Escape {@code KeyStroke} binding, in source order
     */
    public static List<String> rawPluginEscapeKeyStrokes(SourceFile file) {
        return PluginSharedUtilityScan.rawPluginEscapeKeyStrokes(file);
    }

    /**
     * Rejects hand-written {@code Files.walk(...)} combined with {@code Files.delete} or
     * {@code Files.deleteIfExists} in the same member body within non-shared first-party plugin
     * sources so plugins reuse {@code PluginRecursiveDeletes}.
     *
     * <p>Comments and string literals are stripped first, and {@code plugins/shared/} is exempt.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden recursive {@code Files.walk} deletion, in source order
     */
    public static List<String> rawPluginRecursiveDeletes(SourceFile file) {
        return PluginSharedUtilityScan.rawPluginRecursiveDeletes(file);
    }

    /**
     * Rejects global {@code Toolkit.getDefaultToolkit().addAWTEventListener(...)} registrations in
     * first-party plugin main sources so plugins consume SDK events or runtime-managed channels.
     *
     * <p>Comments and string literals are stripped first.
     *
     * @param file a source file already read from disk
     * @return one message per forbidden {@code addAWTEventListener} call, in source order
     */
    public static List<String> rawPluginAwtEventListeners(SourceFile file) {
        return PluginSharedUtilityScan.rawPluginAwtEventListeners(file);
    }

    /**
     * Blanks out {@code //} line comments, block comments and string/char literals, preserving
     * newlines and every other character position.
     *
     * <p>The quirks are deliberate and fixture-proven: an unterminated block comment swallows the
     * rest of the file, a newline inside a string literal ends the literal, and a text block is read
     * as a sequence of ordinary string literals. Changing any of that changes which references a
     * plugin can hide.
     *
     * @param source raw Java source text
     * @return source text with comments and string/character literals replaced by spaces while preserving newlines
     */
    public static String stripCommentsAndStrings(String source) {
        StringBuilder output = new StringBuilder(source.length());
        int state = 0;
        boolean escaped = false;
        int index = 0;
        while (index < source.length()) {
            char character = source.charAt(index);
            switch (state) {
                case 0 -> {
                    if (source.startsWith("//", index)) {
                        output.append(' ');
                        state = 1;
                        index += 2;
                    } else if (source.startsWith("/*", index)) {
                        output.append(' ');
                        state = 2;
                        index += 2;
                    } else if (character == '"') {
                        output.append(' ');
                        state = 3;
                        index++;
                    } else if (character == '\'') {
                        output.append(' ');
                        state = 4;
                        index++;
                    } else {
                        output.append(character);
                        index++;
                    }
                }
                case 1 -> {
                    if (character == '\n') {
                        output.append('\n');
                        state = 0;
                    }
                    index++;
                }
                case 2 -> {
                    if (source.startsWith("*/", index)) {
                        output.append(' ');
                        state = 0;
                        index += 2;
                    } else {
                        if (character == '\n') {
                            output.append('\n');
                        }
                        index++;
                    }
                }
                case 3, 4 -> {
                    char closingQuote = state == 3 ? '"' : '\'';
                    if (character == '\\' && !escaped) {
                        escaped = true;
                        index++;
                    } else if (escaped) {
                        escaped = false;
                        index++;
                    } else if (character == closingQuote) {
                        output.append(' ');
                        state = 0;
                        index++;
                    } else if (character == '\n') {
                        output.append('\n');
                        state = 0;
                        index++;
                    } else {
                        index++;
                    }
                }
            }
        }
        return output.toString();
    }

    private static Rule importRule(String declaration, String message) {
        return new Rule(Pattern.compile("import (?:static\\s+)?" + declaration + ";"), message);
    }

    /** A compiled rule and the words it contributes to a message. */
    private record Rule(Pattern pattern, String message) {}

    /** A host-UI token as written in the message, and the whitespace-tolerant pattern it matches. */
    private record TokenRule(String token, Pattern pattern) {}
}
