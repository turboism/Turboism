package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The source-level rules and the lexer that decides what counts as code.
 *
 * <p>The fixtures are the source-shaped half of {@code scripts/test/test_module_boundaries.py},
 * moved in-process: each one used to cost a full Gradle build, and none of them needed a project
 * model. Messages are asserted whole, because the gate's output is the review surface.
 *
 * <p>The comment and string cases are not decoration: they are the proof that the quirks in
 * {@link JavaSourceScan#stripCommentsAndStrings(String)} are intentional. A plugin that writes
 * {@code SwingUtilities.getWindowAncestor(} in a comment, or a forbidden package name in a string
 * literal, must keep passing.
 */
class JavaSourceScanTest {

    private static final String FIXTURE = "plugins/fixture/src/main/java/Fixture.java";

    private static final String INTERNAL_NOTE = "internal management contracts are not a plugin API";

    @Test
    void confinesHostLiteralsToAdaptersAndTheExactPolicyConstant() {
        String root = "runtime/src/main/java/dev/turboism/";
        String access = "class Fixture { String owner = \"com.live2d.fixture.Host\"; }";
        assertEquals(
                1,
                JavaSourceScan.hostPackageLiterals(
                                new JavaSourceScan.SourceFile(root + "ui/Fixture.java", List.of(access)))
                        .size());
        assertTrue(JavaSourceScan.hostPackageLiterals(
                        new JavaSourceScan.SourceFile(root + "adapter/Fixture.java", List.of(access)))
                .isEmpty());
        assertTrue(JavaSourceScan.hostPackageLiterals(
                        new JavaSourceScan.SourceFile(root + "mapping/Fixture.java", List.of(access)))
                .isEmpty());
        assertTrue(JavaSourceScan.hostPackageLiterals(
                        new JavaSourceScan.SourceFile(root + "automesh/host/Fixture.java", List.of(access)))
                .isEmpty());
        assertTrue(JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of("// com.live2d.fixture.Host", "/* \"com/live2d/fixture/Host\" */")))
                .isEmpty());
        String policy = "public static final String CUBISM_RESOURCE_PREFIX = \"com/live2d/\";";
        assertTrue(JavaSourceScan.hostPackageLiterals(
                        new JavaSourceScan.SourceFile(root + "internal/HostPackagePolicy.java", List.of(policy)))
                .isEmpty());
        assertEquals(
                1,
                JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                                root + "internal/HostPackagePolicy.java", List.of(access)))
                        .size());
        assertEquals(
                1,
                JavaSourceScan.hostPackageLiterals(
                                new JavaSourceScan.SourceFile(root + "ui/Fixture.java", List.of(policy)))
                        .size());
    }

    /**
     * The composition layer reaches host classes only through an adapter type, so both host families
     * are forbidden there while the runtime rules keep their Cubism-only scope.
     */
    @Test
    void forbidsEveryHostLiteralInTheCompositionLayer() {
        String bootstrap = "bootstrap/src/main/java/dev/turboism/bootstrap/Fixture.java";
        assertEquals(
                List.of("Forbidden bootstrap host-package literal in " + bootstrap + ":1"
                        + ": name the class through a :runtime adapter type"),
                JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                        bootstrap, List.of("class Fixture { String owner = \"com.live2d.fixture.Host\"; }"))));
        assertEquals(
                1,
                JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                                bootstrap, List.of("class Fixture { String owner = \"com/live2d/fixture/Host\"; }")))
                        .size());
        assertEquals(
                1,
                JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                                bootstrap, List.of("class Fixture { String owner = \"com.jogamp.opengl.GL3\"; }")))
                        .size());
        assertEquals(
                1,
                JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                                bootstrap, List.of("class Fixture { String owner = \"com/jogamp/opengl/GL3\"; }")))
                        .size());
        assertTrue(JavaSourceScan.hostPackageLiterals(new JavaSourceScan.SourceFile(
                        bootstrap, List.of("// com.live2d.fixture.Host", "/* \"com/jogamp/opengl/GL3\" */")))
                .isEmpty());
        assertTrue(JavaSourceScan.hostPackageLiterals(
                        new JavaSourceScan.SourceFile(bootstrap, List.of("class Fixture { int size = 3; }")))
                .isEmpty());
    }

    @Test
    void reportsAForbiddenImport() {
        assertEquals(
                List.of("Forbidden import in " + FIXTURE
                        + ":1: SDK/plugins must not import runtime parameter internals"),
                JavaSourceScan.restrictedImports(
                        source("import dev.turboism.core.parameter.ForbiddenType;", "class Fixture {}")));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "import dev.turboism.internal.core.ShellServices;         |SDK/public modules must not import runtime internal packages",
                "import com.live2d.foo.Bar;                               |SDK/plugins must not import Cubism internal packages (com.live2d)",
                "import static com.live2d.foo.Bar.baz;                    |SDK/plugins must not import Cubism internal packages (com.live2d)",
                "import dev.turboism.core.mesh.MeshOps;                   |SDK/plugins must not import runtime mesh internals",
                "import dev.turboism.core.psd.PsdDocument;                |SDK/plugins must not import runtime PSD internals",
                "import dev.turboism.core.mirror.MirrorOps;               |SDK/plugins must not import runtime mirror internals",
                "import dev.turboism.persistence.config.TypedConfig;      |SDK/plugins must not import the runtime persistence kernel (:persistence-core)",
                "import dev.turboism.compatibility.policy.Policy;         |SDK/plugins must not import the compatibility admission policy (:compatibility-policy)",
                "import dev.turboism.sdk.event.cubism.OldEvent;           |SDK/plugins must not import the retired dev.turboism.sdk.event.cubism package (Cubism events live in dev.turboism.sdk.cubism.event)",
                "import dev.turboism.distribution.preview.PreviewBundle;  |Forbidden distribution import in " + FIXTURE
                        + ":1",
            })
    void reportsEachForbiddenImportFamily(String line, String expected) {
        List<String> violations = JavaSourceScan.restrictedImports(source(line, "class Fixture {}"));

        assertEquals(1, violations.size(), violations.toString());
        // The distribution import has its own message shape, so the expected text is either the
        // whole message or the message suffix the family appends after the line number.
        String violation = violations.get(0);
        assertTrue(violation.equals(expected) || violation.endsWith(": " + expected), violation);
    }

    @Test
    void reportsTheRetiredPackageDeclaration() {
        assertEquals(
                List.of(FIXTURE + ": Retired package dev.turboism.sdk.event.cubism must not be reintroduced "
                        + "(Cubism events live in dev.turboism.sdk.cubism.event)"),
                JavaSourceScan.forbiddenPackageDeclarations(
                        source("package dev.turboism.sdk.event.cubism;", "class Fixture {}")));
    }

    @Test
    void reportsAForbiddenQualifiedReference() {
        assertEquals(
                List.of("Forbidden fully-qualified reference 'dev.turboism.core.parameter.ForbiddenType.value' in "
                        + FIXTURE + ": SDK/plugins must not reference runtime core internals"),
                JavaSourceScan.qualifiedReferences(
                        source(
                                "class Fixture { Object value() { return dev.turboism.core.parameter.ForbiddenType.value; } }")));
    }

    @Test
    void reportsOneReferencePerRule() {
        List<String> violations = JavaSourceScan.qualifiedReferences(source(
                "class Fixture {",
                "    Object a() { return com.live2d.foo.Bar.value; }",
                "    Object b() { return dev.turboism.persistence.config.TypedConfig.value; }",
                "    Object c() { return dev.turboism.compatibility.policy.Policy.value; }",
                "    Object d() { return dev.turboism.distribution.preview.Preview.value; }",
                "}"));

        assertEquals(
                List.of(
                        "Forbidden fully-qualified reference 'com.live2d.foo.Bar.value' in " + FIXTURE
                                + ": SDK/plugins must not reference Cubism internal packages (com.live2d)",
                        "Forbidden fully-qualified reference 'dev.turboism.persistence.config.TypedConfig.value' in "
                                + FIXTURE
                                + ": SDK/plugins must not reference the runtime persistence kernel (:persistence-core)",
                        "Forbidden fully-qualified reference 'dev.turboism.compatibility.policy.Policy.value' in "
                                + FIXTURE
                                + ": SDK/plugins must not reference the compatibility admission policy "
                                + "(:compatibility-policy)",
                        "Forbidden fully-qualified reference 'dev.turboism.distribution.preview.Preview.value' in "
                                + FIXTURE + ": SDK/plugins must not reference distribution internals"),
                violations);
    }

    @Test
    void keepsStaticImportsInTheQualifiedReferenceScan() {
        // A non-static import is filtered out, but `import static` stays: it is the only way a
        // fully-qualified reference can reach the source without repeating the package name.
        assertEquals(List.of(), JavaSourceScan.qualifiedReferences(source("import dev.turboism.core.mesh.MeshOps;")));
        assertEquals(
                List.of("Forbidden fully-qualified reference 'dev.turboism.core.mesh.MeshOps.apply' in " + FIXTURE
                        + ": SDK/plugins must not reference runtime core internals"),
                JavaSourceScan.qualifiedReferences(source("import static dev.turboism.core.mesh.MeshOps.apply;")));
    }

    @Test
    void reportsAnInternalContractImportAndReference() {
        assertEquals(
                List.of("Forbidden internal-contract import in " + FIXTURE + ":1: " + INTERNAL_NOTE),
                JavaSourceScan.internalContractReferences(
                        source("import dev.turboism.internal.core.ShellServices;", "class Fixture {}")));
        assertEquals(
                List.of("Forbidden internal-contract reference 'dev.turboism.internal.core.ShellServices.instance' in "
                        + FIXTURE + ": " + INTERNAL_NOTE),
                JavaSourceScan.internalContractReferences(source(
                        "class Fixture { Object services = dev.turboism.internal.core.ShellServices.instance(); }")));
    }

    @Test
    void reportsHostUiTraversalThroughWhitespaceVariants() {
        assertEquals(
                List.of("Plugin-owned external Swing views must not discover or mutate host UI trees; "
                        + "forbidden token 'SwingUtilities.getWindowAncestor(' in " + FIXTURE),
                JavaSourceScan.hostUiTraversal(source(
                        "import javax.swing.SwingUtilities;",
                        "class Fixture { void inspect(javax.swing.JComponent c) "
                                + "{ java.awt.Window w = SwingUtilities . getWindowAncestor(c); } }")));
    }

    @Test
    void reportsEachHostUiTraversalToken() {
        assertEquals(
                List.of(
                        "Plugin-owned external Swing views must not discover or mutate host UI trees; "
                                + "forbidden token 'SwingUtilities.getRoot(' in " + FIXTURE,
                        "Plugin-owned external Swing views must not discover or mutate host UI trees; "
                                + "forbidden token '.getTopLevelAncestor()' in " + FIXTURE),
                JavaSourceScan.hostUiTraversal(source(
                        "class Fixture {",
                        "    Object root(javax.swing.JComponent c) { return SwingUtilities.getRoot(c); }",
                        "    java.awt.Container top(java.awt.Component c) { return c.getTopLevelAncestor(); }",
                        "}")));
    }

    @Test
    void ignoresHostUiTokensInCommentsAndStrings() {
        // The fixture that proves the lexer earns its keep.
        assertEquals(
                List.of(),
                JavaSourceScan.hostUiTraversal(source(
                        "class Fixture { // SwingUtilities.getWindowAncestor( stays a comment",
                        "    String note = \"SwingUtilities.getRoot(\";",
                        "}")));
    }

    @Test
    void ignoresForbiddenReferencesInCommentsAndStrings() {
        assertEquals(
                List.of(),
                JavaSourceScan.qualifiedReferences(source(
                        "class Fixture {",
                        "    // dev.turboism.core.mesh.MeshOps is not referenced here",
                        "    /* dev.turboism.persistence.config.TypedConfig neither */",
                        "    String note = \"dev.turboism.internal.core.ShellServices\";",
                        "    char quote = '\\'';",
                        "}")));
    }

    @Test
    void reportsEveryLineOfAFixtureFile() {
        assertEquals(
                List.of(
                        "Forbidden import in " + FIXTURE
                                + ":1: SDK/public modules must not import runtime internal packages",
                        "Forbidden import in " + FIXTURE + ":3: SDK/plugins must not import Cubism internal packages "
                                + "(com.live2d)"),
                JavaSourceScan.restrictedImports(source(
                        "import dev.turboism.internal.core.ShellServices;",
                        "",
                        "import com.live2d.foo.Bar;",
                        "class Fixture {}")));
    }

    @Test
    void blanksCommentsAndLiteralsInPlace() {
        assertEquals("a  \nc", JavaSourceScan.stripCommentsAndStrings("a // b\nc"));
        assertEquals("x  z", JavaSourceScan.stripCommentsAndStrings("x/*y*/z"));
        assertEquals("x  z", JavaSourceScan.stripCommentsAndStrings("x\"y\"z"));
        assertEquals("x  y", JavaSourceScan.stripCommentsAndStrings("x'a'y"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // An escaped closing quote keeps the literal open.
                "x\"a\\\"b\"y",
                // A backslash before a newline does not end the literal.
                "x\"a\\\nb\"y",
            })
    void keepsTheLiteralOpenAcrossEscapes(String input) {
        assertEquals("x  y", JavaSourceScan.stripCommentsAndStrings(input));
    }

    @Test
    void endsAStringLiteralAtANewline() {
        // Kotlin and Java agree that an unterminated literal ends at the line end; the newline is
        // preserved so the next line's line numbers still match the file.
        assertEquals("a \nc ", JavaSourceScan.stripCommentsAndStrings("a\"b\nc\"d"));
    }

    @Test
    void swallowsTheRestOfAnUnterminatedBlockComment() {
        assertEquals("a \n", JavaSourceScan.stripCommentsAndStrings("a/*b\nc"));
    }

    @Test
    void readsATextBlockAsSuccessiveStringLiterals() {
        // Preserved quirk: the lexer has no text-block state, so each `"` opens or closes a literal.
        assertEquals("      ", JavaSourceScan.stripCommentsAndStrings("\"\"\"x\"\"\""));
    }

    @Test
    void reportsDirectExecutorAndMapperConstructionOutsideTheCanonicalFactories() {
        String root = "runtime/src/main/java/dev/turboism/";
        String execNote = "use RuntimeThreads so thread naming, daemon flags and rejection stay canonical";
        assertEquals(
                List.of("Forbidden runtime construction 'Executors.new*' in " + root + "ui/Fixture.java:1: "
                        + execNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java", List.of("class F { Object e = Executors.newFixedThreadPool(2); }"))));
        assertEquals(
                List.of("Forbidden runtime construction 'new ThreadPoolExecutor' in " + root + "ui/Fixture.java:1: "
                        + execNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of("class F { Object e = new ThreadPoolExecutor(1, 1, 0L, null, null); }"))));
        assertEquals(
                List.of("Forbidden runtime construction 'new ScheduledThreadPoolExecutor' in " + root
                        + "ui/Fixture.java:1: " + execNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of("class F { Object e = new ScheduledThreadPoolExecutor(1); }"))));
        assertEquals(
                List.of("Forbidden runtime construction 'new ObjectMapper' in " + root + "ui/Fixture.java:1: "
                        + "use RuntimeJson so Jackson hardening stays canonical"),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java", List.of("class F { Object m = new ObjectMapper(); }"))));
    }

    @Test
    void admitsTheCanonicalFactoriesAndIgnoresMentionsInCommentsAndStrings() {
        String root = "runtime/src/main/java/dev/turboism/";
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "runtime/exec/RuntimeThreads.java",
                        List.of("class F { Object e = new ThreadPoolExecutor(1, 1, 0L, null, null); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "runtime/json/RuntimeJson.java", List.of("class F { Object m = new ObjectMapper(); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of(
                                "class F {",
                                "    // new ObjectMapper() belongs in RuntimeJson",
                                "    /* Executors.newFixedThreadPool(2) neither */",
                                "    String note = \"new ThreadPoolExecutor(1, 1, 0L, null, null)\";",
                                "}")))
                .isEmpty());
    }

    @Test
    void ignoresDirectConstructionOutsideTheRuntimeTree() {
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        "sdk/src/main/java/Fixture.java", List.of("class F { Object m = new ObjectMapper(); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        "plugins/ui-theme/src/main/java/Fixture.java",
                        List.of("class F { Object z = new ZipFile(\"a.zip\"); }")))
                .isEmpty());
    }

    @Test
    void reportsDirectZipConstructionOutsideStrictZipArchiveAndAllowlistedOptimizations() {
        String root = "runtime/src/main/java/dev/turboism/";
        String zipNote = "use StrictZipArchive so EOCD, CEN/LOC, CRC, and ratio checks stay canonical";
        assertEquals(
                List.of("Forbidden runtime construction 'new ZipFile' in " + root + "ui/Fixture.java:1: " + zipNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java", List.of("class F { Object z = new ZipFile(\"a.zip\"); }"))));
        assertEquals(
                List.of("Forbidden runtime construction 'new ZipFile' in " + root + "ui/Fixture.java:1: " + zipNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of("class F { Object z = new java.util.zip.ZipFile(\"a.zip\"); }"))));
        assertEquals(
                List.of("Forbidden runtime construction 'new ZipInputStream' in " + root + "ui/Fixture.java:1: "
                        + zipNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java", List.of("class F { Object z = new ZipInputStream(null); }"))));
        assertEquals(
                List.of("Forbidden runtime construction 'new ZipInputStream' in " + root + "ui/Fixture.java:1: "
                        + zipNote),
                JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of("class F { Object z = new java.util.zip.ZipInputStream(null); }"))));
    }

    @Test
    void admitsStrictZipArchiveAllowlistedHostOptimizationsAndZipComments() {
        String root = "runtime/src/main/java/dev/turboism/";
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "core/archive/StrictZipArchive.java",
                        List.of("class F { Object z = new ZipFile(\"a.zip\"); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "adapter/cubism/optimization/modelopen/ArchiveReadBridge.java",
                        List.of("class F { Object z = new ZipInputStream(null); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "adapter/cubism/optimization/triangulation/LazyTriangulationEdgePreparation.java",
                        List.of("class F { Object z = new ZipFile(\"a.zip\"); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "adapter/cubism/optimization/triangulation/TextureAtlasTriangleSetTransformer.java",
                        List.of("class F { Object z = new ZipFile(\"a.zip\"); }")))
                .isEmpty());
        assertTrue(JavaSourceScan.directRuntimeConstructions(new JavaSourceScan.SourceFile(
                        root + "ui/Fixture.java",
                        List.of(
                                "class F {",
                                "    // new ZipFile(\"a.zip\") belongs in StrictZipArchive",
                                "    /* new ZipInputStream(null) neither */",
                                "    String note = \"new ZipFile(\\\"a.zip\\\")\";",
                                "}")))
                .isEmpty());
    }

    @Test
    void rejectsSingleArgumentCommonPoolAsyncCallsWithNestedDelimiters() {
        String note = "pass an explicit bounded executor instead of relying on ForkJoinPool.commonPool()";
        List<String> violations = JavaSourceScan.commonPoolAsyncCalls(source(
                "import java.util.concurrent.CompletableFuture;",
                "class Fixture {",
                "    Object a() { return CompletableFuture.supplyAsync(() -> foo(a, b)); }",
                "    Object b() { return java.util.concurrent.CompletableFuture.runAsync(() -> { int x = 1, y = 2; }); }",
                "    Object c(java.util.concurrent.Executor ex) {",
                "        return CompletableFuture.supplyAsync(() -> CompletableFuture.runAsync(this::work), ex);",
                "    }",
                "}"));
        assertEquals(
                List.of(
                        "Forbidden commonPool call 'CompletableFuture.supplyAsync(...)' in " + FIXTURE + ":3: " + note,
                        "Forbidden commonPool call 'CompletableFuture.runAsync(...)' in " + FIXTURE + ":4: " + note,
                        "Forbidden commonPool call 'CompletableFuture.runAsync(...)' in " + FIXTURE + ":6: " + note),
                violations);
    }

    @Test
    void allowsTwoArgumentAsyncCallsAndIgnoresCommentsAndStrings() {
        assertEquals(
                List.of(),
                JavaSourceScan.commonPoolAsyncCalls(source(
                        "import java.util.concurrent.CompletableFuture;",
                        "class Fixture {",
                        "    Object a(java.util.concurrent.Executor ex) {",
                        "        return CompletableFuture.supplyAsync(() -> foo(a, b), ex);",
                        "    }",
                        "    Object b(java.util.concurrent.Executor ex) {",
                        "        return CompletableFuture.runAsync(() -> { int x = 1, y = 2; }, ex);",
                        "    }",
                        "    // CompletableFuture.supplyAsync(() -> 1)",
                        "    /* CompletableFuture.runAsync(this::work) */",
                        "    String note = \"CompletableFuture.supplyAsync(() -> 1)\";",
                        "}")));
    }

    @Test
    void rejectsClassReaderClassWriterSubclassesAndCommonSuperOverridesInRuntimeAdapters() {
        String root = "runtime/src/main/java/dev/turboism/";
        String adapterFile = root + "adapter/cubism/Fixture.java";
        List<String> violations = JavaSourceScan.runtimeClassWriterBoundaries(new JavaSourceScan.SourceFile(
                adapterFile,
                List.of(
                        "import org.objectweb.asm.ClassReader;",
                        "import org.objectweb.asm.ClassWriter;",
                        "class Fixture {",
                        "    static final class Custom extends ClassWriter { Custom() { super(0); } }",
                        "    ClassWriter anon(ClassReader r) {",
                        "        return new ClassWriter(new ClassReader(new byte[0]), ClassWriter.COMPUTE_FRAMES) {",
                        "            @Override protected String getCommonSuperClass(String a, String b) { return a; }",
                        "        };",
                        "    }",
                        "    ClassWriter plain(ClassReader reader, byte[] raw) {",
                        "        ClassWriter a = new ClassWriter(reader, 0);",
                        "        ClassWriter b = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);",
                        "        return new ClassWriter(new ClassReader(raw), ClassWriter.COMPUTE_MAXS);",
                        "    }",
                        "}")));
        assertEquals(8, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("extends ClassWriter"), violations.get(0));
        assertTrue(violations.get(1).contains("new ClassWriter(...) {"), violations.get(1));
        assertTrue(violations.get(2).contains("forbidden direct 'new ClassWriter(...)'"), violations.get(2));
        assertTrue(violations.get(3).contains("forbidden direct 'new ClassWriter(...)'"), violations.get(3));
        assertTrue(violations.get(4).contains("forbidden direct 'new ClassWriter(...)'"), violations.get(4));
        assertTrue(violations.get(5).contains("forbidden direct 'new ClassReader(...)'"), violations.get(5));
        assertTrue(violations.get(6).contains("forbidden direct 'new ClassReader(...)'"), violations.get(6));
        assertTrue(violations.get(7).contains("getCommonSuperClass"), violations.get(7));
    }

    @Test
    void allowsAdapterBytecodeAndCommentMentionsWhileRejectingHostClassWritersDirectConstruction() {
        String root = "runtime/src/main/java/dev/turboism/";
        assertTrue(JavaSourceScan.runtimeClassWriterBoundaries(new JavaSourceScan.SourceFile(
                        root + "adapter/bytecode/AdapterBytecode.java",
                        List.of(
                                "class AdapterBytecode {",
                                "    static final class W extends ClassWriter { W() { super(0); } }",
                                "    ClassReader cr(byte[] raw) { return new ClassReader(raw); }",
                                "    ClassWriter plain(ClassReader r) { return new ClassWriter(r, 0); }",
                                "    ClassWriter cw(ClassReader r) {",
                                "        return new ClassWriter(r, 0) {",
                                "            @Override protected String getCommonSuperClass(String a, String b) { return a; }",
                                "        };",
                                "    }",
                                "}")))
                .isEmpty());
        assertTrue(JavaSourceScan.runtimeClassWriterBoundaries(new JavaSourceScan.SourceFile(
                        root + "adapter/cubism/optimization/triangulation/TriangulationEdgeIndexPatcher.java",
                        List.of(
                                "/** {@code getCommonSuperClass} falls back to java/lang/Object; extends ClassWriter */",
                                "class TriangulationEdgeIndexPatcher {",
                                "    // new ClassWriter(reader, 0) { } new ClassReader(raw)",
                                "    String doc = \"new ClassWriter(0) new ClassReader(raw) getCommonSuperClass(a, b)\";",
                                "}")))
                .isEmpty());
        List<String> hostWritersViolations = JavaSourceScan.runtimeClassWriterBoundaries(new JavaSourceScan.SourceFile(
                root + "adapter/cubism/optimization/HostClassWriters.java",
                List.of(
                        "class HostClassWriters {",
                        "    ClassReader cr(byte[] raw) { return new ClassReader(raw); }",
                        "    ClassWriter cw(ClassReader r) { return new ClassWriter(r, 0); }",
                        "}")));
        assertEquals(2, hostWritersViolations.size(), hostWritersViolations.toString());
    }

    @Test
    void extractsImportAndInlineRuntimePackageReferencesWithLineNumbers() {
        List<JavaSourceScan.QualifiedReference> references =
                JavaSourceScan.runtimePackageReferences(new JavaSourceScan.SourceFile(
                        "runtime/src/main/java/dev/turboism/adapter/host/Fixture.java",
                        List.of(
                                "package dev.turboism.adapter.host;",
                                "",
                                "import dev.turboism.sdk.plugin.Registration;",
                                "import static dev.turboism.core.runtime.work.FatalErrors.*;",
                                "import org.objectweb.asm.ClassWriter;",
                                "import java.lang.instrument.Instrumentation;",
                                "final class Fixture {",
                                "    void run() {",
                                "        dev.turboism.kernel.RecentPreviewDiagnostics.emit(\"x\");",
                                "        Runnable r = dev.turboism.kernel.RecentPreviewDiagnostics::emit;",
                                "        Object cw = new org.objectweb.asm.ClassWriter(0);",
                                "        java.lang.instrument.ClassFileTransformer t = null;",
                                "        Object spaced = dev . turboism . ui . mesh . MeshToolbarSelectorContract.CAPABILITY_ID;",
                                "    }",
                                "}")));

        assertEquals(
                List.of(
                        new JavaSourceScan.QualifiedReference(3, "dev.turboism.sdk.plugin.Registration"),
                        new JavaSourceScan.QualifiedReference(4, "dev.turboism.core.runtime.work.FatalErrors.*"),
                        new JavaSourceScan.QualifiedReference(5, "org.objectweb.asm.ClassWriter"),
                        new JavaSourceScan.QualifiedReference(6, "java.lang.instrument.Instrumentation"),
                        new JavaSourceScan.QualifiedReference(9, "dev.turboism.kernel.RecentPreviewDiagnostics.emit"),
                        new JavaSourceScan.QualifiedReference(10, "dev.turboism.kernel.RecentPreviewDiagnostics"),
                        new JavaSourceScan.QualifiedReference(11, "org.objectweb.asm.ClassWriter"),
                        new JavaSourceScan.QualifiedReference(12, "java.lang.instrument.ClassFileTransformer"),
                        new JavaSourceScan.QualifiedReference(
                                13, "dev.turboism.ui.mesh.MeshToolbarSelectorContract.CAPABILITY_ID")),
                references);
    }

    @Test
    void ignoresRuntimePackageReferencesInPackageCommentsAndStrings() {
        List<JavaSourceScan.QualifiedReference> references =
                JavaSourceScan.runtimePackageReferences(new JavaSourceScan.SourceFile(
                        "runtime/src/main/java/dev/turboism/ui/toolbar/Fixture.java",
                        List.of(
                                "package dev.turboism.ui.toolbar;",
                                "/** Mentions dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator */",
                                "final class Fixture {",
                                "    // dev.turboism.kernel.RecentPreviewDiagnostics.emit(\"x\");",
                                "    /* org.objectweb.asm.ClassWriter and java.lang.instrument.Instrumentation */",
                                "    String a = \"dev.turboism.adapter.host.HostSession\";",
                                "    String b = \"org.objectweb.asm.ClassReader\";",
                                "    String c = \"java.lang.instrument.Instrumentation\";",
                                "    String d = \"other.dev.turboism.kernel.NotRoot\";",
                                "    Object e = other.dev.turboism.kernel.NotRoot.value;",
                                "}")));

        assertEquals(List.of(), references);
    }

    @Test
    void extractsImportStaticImportAndInlineBootstrapPackageReferencesWithLineNumbers() {
        List<JavaSourceScan.QualifiedReference> references =
                JavaSourceScan.bootstrapPackageReferences(new JavaSourceScan.SourceFile(
                        "bootstrap/src/main/java/dev/turboism/bootstrap/Fixture.java",
                        List.of(
                                "package dev.turboism.bootstrap;",
                                "",
                                "import dev.turboism.bootstrap.carrier.PerformanceProbeCarrier;",
                                "import static dev.turboism.bootstrap.startup.StartupLoadingWindow.show;",
                                "import dev.turboism.sdk.plugin.Registration;",
                                "final class Fixture {",
                                "    void run() {",
                                "        dev.turboism.bootstrap.contributor.MyContributor.register();",
                                "        Runnable r = dev.turboism.bootstrap.contributor.MyContributor::new;",
                                "        Object spaced = dev . turboism . bootstrap . carrier . PerformanceProbeCarrier.class;",
                                "    }",
                                "}")));

        assertEquals(
                List.of(
                        new JavaSourceScan.QualifiedReference(
                                3, "dev.turboism.bootstrap.carrier.PerformanceProbeCarrier"),
                        new JavaSourceScan.QualifiedReference(
                                4, "dev.turboism.bootstrap.startup.StartupLoadingWindow.show"),
                        new JavaSourceScan.QualifiedReference(
                                8, "dev.turboism.bootstrap.contributor.MyContributor.register"),
                        new JavaSourceScan.QualifiedReference(9, "dev.turboism.bootstrap.contributor.MyContributor"),
                        new JavaSourceScan.QualifiedReference(
                                10, "dev.turboism.bootstrap.carrier.PerformanceProbeCarrier.class")),
                references);
    }

    @Test
    void ignoresBootstrapPackageReferencesInPackageCommentsAndStrings() {
        List<JavaSourceScan.QualifiedReference> references =
                JavaSourceScan.bootstrapPackageReferences(new JavaSourceScan.SourceFile(
                        "bootstrap/src/main/java/dev/turboism/bootstrap/carrier/Fixture.java",
                        List.of(
                                "package dev.turboism.bootstrap.carrier;",
                                "/** Mentions dev.turboism.bootstrap.contributor.MyContributor */",
                                "final class Fixture {",
                                "    // dev.turboism.bootstrap.startup.StartupLoadingWindow.show();",
                                "    /* dev.turboism.bootstrap.TurboismAgent */",
                                "    String a = \"dev.turboism.bootstrap.contributor.MyContributor\";",
                                "    String b = \"dev.turboism.bootstrap.TurboismAgent\";",
                                "    Object c = other.dev.turboism.bootstrap.contributor.NotRoot.value;",
                                "}")));

        assertEquals(List.of(), references);
    }

    @Test
    void scansSharedPluginSourceFilesAcrossPluginRuleFamilies() {
        String sharedPath =
                "plugins/shared/declarative-mesh/src/main/java/dev/turboism/plugin/declarativemesh/Shared.java";
        JavaSourceScan.SourceFile sharedFile = new JavaSourceScan.SourceFile(
                sharedPath,
                List.of(
                        "package dev.turboism.plugin.declarativemesh;",
                        "import com.live2d.cubism.Host;",
                        "class Shared {",
                        "    Object a() { return dev.turboism.core.mesh.MeshOps.apply(); }",
                        "    Object b() { return dev.turboism.internal.core.ShellServices.instance(); }",
                        "    Object c(javax.swing.JComponent c) { return SwingUtilities.getWindowAncestor(c); }",
                        "}"));

        assertEquals(
                List.of("Forbidden import in " + sharedPath
                        + ":2: SDK/plugins must not import Cubism internal packages (com.live2d)"),
                JavaSourceScan.restrictedImports(sharedFile));
        assertEquals(
                List.of("Forbidden fully-qualified reference 'dev.turboism.core.mesh.MeshOps.apply' in " + sharedPath
                        + ": SDK/plugins must not reference runtime core internals"),
                JavaSourceScan.qualifiedReferences(sharedFile));
        assertEquals(
                List.of("Forbidden internal-contract reference 'dev.turboism.internal.core.ShellServices.instance' in "
                        + sharedPath + ": " + INTERNAL_NOTE),
                JavaSourceScan.internalContractReferences(sharedFile));
        assertEquals(
                List.of("Plugin-owned external Swing views must not discover or mutate host UI trees; "
                        + "forbidden token 'SwingUtilities.getWindowAncestor(' in " + sharedPath),
                JavaSourceScan.hostUiTraversal(sharedFile));
    }

    @Test
    void rejectsDirectOsNameReadsOutsideRuntimeEnvAndAllowsRuntimeEnvAndComments() {
        String updatePath = "runtime/src/main/java/dev/turboism/update/Fixture.java";
        List<String> violations = JavaSourceScan.directOsNameReads(new JavaSourceScan.SourceFile(
                updatePath,
                List.of(
                        "package dev.turboism.update;",
                        "/** Mentions \"os.name\" in Javadoc. */",
                        "class Fixture {",
                        "    // System.getProperty(\"os.name\")",
                        "    boolean a() { return System.getProperty(\"os.name\", \"\").contains(\"win\"); }",
                        "    private static final String KEY = \"os.name\";",
                        "}")));
        assertEquals(2, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains(updatePath + ":5"), violations.get(0));
        assertTrue(violations.get(1).contains(updatePath + ":6"), violations.get(1));

        assertEquals(
                List.of(),
                JavaSourceScan.directOsNameReads(new JavaSourceScan.SourceFile(
                        "runtime/src/main/java/dev/turboism/runtime/env/HostOperatingSystem.java",
                        List.of("class HostOperatingSystem { String s = System.getProperty(\"os.name\", \"\"); }"))));
    }

    @Test
    void rejectsRawAtomicMoveOutsideCoreIoInMainAndToolingAndAllowsCoreIoAndComments() {
        String toolingPath = "runtime/src/tooling/java/dev/turboism/mapping/draft/Fixture.java";
        List<String> violations = JavaSourceScan.rawAtomicMoveCalls(new JavaSourceScan.SourceFile(
                toolingPath,
                List.of(
                        "package dev.turboism.mapping.draft;",
                        "import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;",
                        "/** Mentions StandardCopyOption.ATOMIC_MOVE in Javadoc. */",
                        "class Fixture {",
                        "    String doc = \"StandardCopyOption.ATOMIC_MOVE\";",
                        "    void m() { Object x = StandardCopyOption.ATOMIC_MOVE; }",
                        "}")));
        assertEquals(2, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains(toolingPath + ":2"), violations.get(0));
        assertTrue(violations.get(1).contains(toolingPath + ":6"), violations.get(1));

        assertEquals(
                List.of(),
                JavaSourceScan.rawAtomicMoveCalls(new JavaSourceScan.SourceFile(
                        "runtime/src/main/java/dev/turboism/core/io/DurableFiles.java",
                        List.of("class DurableFiles { Object x = StandardCopyOption.ATOMIC_MOVE; }"))));
    }

    @Test
    void rejectsDirectForkJoinCommonPoolCallsAndStaticImportsAndIgnoresComments() {
        String note = "pass an explicit bounded executor instead of relying on ForkJoinPool.commonPool()";
        List<String> violations = JavaSourceScan.commonPoolAsyncCalls(source(
                "import java.util.concurrent.ForkJoinPool;",
                "import static java.util.concurrent.ForkJoinPool.commonPool;",
                "class Fixture {",
                "    Object a() { return ForkJoinPool.commonPool().submit(() -> {}); }",
                "    Object b() { return java.util.concurrent.ForkJoinPool . commonPool(); }",
                "    // ForkJoinPool.commonPool()",
                "    /* import static java.util.concurrent.ForkJoinPool.commonPool; */",
                "    String doc = \"ForkJoinPool.commonPool()\";",
                "}"));
        assertEquals(
                List.of(
                        "Forbidden commonPool static import 'ForkJoinPool.commonPool' in " + FIXTURE + ":2: " + note,
                        "Forbidden commonPool call 'ForkJoinPool.commonPool()' in " + FIXTURE + ":4: " + note,
                        "Forbidden commonPool call 'ForkJoinPool.commonPool()' in " + FIXTURE + ":5: " + note),
                violations);
    }

    @Test
    void rejectsRawEdtDispatchInRuntimeOutsideEdtDispatchAndAllowsEdtDispatchAndNonRuntime() {
        String runtimeFile = "runtime/src/main/java/dev/turboism/ui/Fixture.java";
        String note =
                "route EDT dispatch through EdtDispatch.post / EdtDispatch.postDeferred / EdtDispatch.call instead of raw SwingUtilities/EventQueue";
        List<String> violations = JavaSourceScan.rawEdtDispatchCalls(new JavaSourceScan.SourceFile(
                runtimeFile,
                List.of(
                        "import static javax.swing.SwingUtilities.invokeLater;",
                        "import static java.awt.EventQueue.invokeAndWait;",
                        "class Fixture {",
                        "    void a() { SwingUtilities.invokeLater(() -> {}); }",
                        "    void b() { EventQueue . invokeLater(() -> {}); }",
                        "    void c() throws Exception { javax.swing.SwingUtilities.invokeAndWait(() -> {}); }",
                        "    void d() throws Exception { java.awt.EventQueue.invokeAndWait(() -> {}); }",
                        "    // SwingUtilities.invokeLater(() -> {})",
                        "    /* EventQueue.invokeAndWait(() -> {}) */",
                        "    String doc = \"SwingUtilities.invokeLater(() -> {})\";",
                        "}")));
        assertEquals(
                List.of(
                        "Forbidden raw EDT dispatch static import in " + runtimeFile + ":1: " + note,
                        "Forbidden raw EDT dispatch static import in " + runtimeFile + ":2: " + note,
                        "Forbidden raw EDT dispatch 'SwingUtilities.invokeLater(...)' in " + runtimeFile + ":4: "
                                + note,
                        "Forbidden raw EDT dispatch 'EventQueue.invokeLater(...)' in " + runtimeFile + ":5: " + note,
                        "Forbidden raw EDT dispatch 'SwingUtilities.invokeAndWait(...)' in " + runtimeFile + ":6: "
                                + note,
                        "Forbidden raw EDT dispatch 'EventQueue.invokeAndWait(...)' in " + runtimeFile + ":7: " + note),
                violations);

        assertTrue(JavaSourceScan.rawEdtDispatchCalls(new JavaSourceScan.SourceFile(
                        "runtime/src/main/java/dev/turboism/ui/host/EdtDispatch.java",
                        List.of("class EdtDispatch { void run(Runnable r) { SwingUtilities.invokeLater(r); } }")))
                .isEmpty());
        assertTrue(JavaSourceScan.rawEdtDispatchCalls(new JavaSourceScan.SourceFile(
                        FIXTURE, List.of("class Fixture { void run(Runnable r) { SwingUtilities.invokeLater(r); } }")))
                .isEmpty());
    }

    @Test
    void rejectsRawPluginEscapeKeyStrokesAndAllowsCommentsStringsImeKeyListenerAndSharedLibs() {
        List<String> violations = JavaSourceScan.rawPluginEscapeKeyStrokes(source(
                "import java.awt.event.KeyEvent;",
                "import javax.swing.KeyStroke;",
                "class Fixture {",
                "    // KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0) in a comment",
                "    /* KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0) in a block comment */",
                "    String doc = \"KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)\";",
                "    void a() { Object k = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0); }",
                "    void b() { Object k = javax.swing.KeyStroke . getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0); }",
                "}"));
        assertEquals(
                List.of(
                        "Forbidden raw Escape KeyStroke binding in " + FIXTURE
                                + ":7: use dev.turboism.plugin.swingutils.SwingDialogShortcuts",
                        "Forbidden raw Escape KeyStroke binding in " + FIXTURE
                                + ":8: use dev.turboism.plugin.swingutils.SwingDialogShortcuts"),
                violations);

        // IME-aware KeyAdapter (such as AcpSlashCommands.java:L281) must not trigger false positives.
        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginEscapeKeyStrokes(new JavaSourceScan.SourceFile(
                        "plugins/acp/src/main/java/dev/turboism/plugin/acp/ui/AcpSlashCommands.java",
                        List.of(
                                "class AcpSlashCommands {",
                                "    void keyPressed(java.awt.event.KeyEvent event) {",
                                "        if (event.getKeyCode() == KeyEvent.VK_ESCAPE) hide();",
                                "    }",
                                "}"))));

        // Shared library implementation itself is exempt.
        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginEscapeKeyStrokes(new JavaSourceScan.SourceFile(
                        "plugins/shared/swing-utils/src/main/java/dev/turboism/plugin/swingutils/SwingDialogShortcuts.java",
                        List.of(
                                "class SwingDialogShortcuts {",
                                "    private static final Object K = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);",
                                "}"))));
    }

    @Test
    void rejectsRawPluginRecursiveDeletesAndAllowsCommentsStringsSeparateMethodsAndSharedLibs() {
        List<String> violations = JavaSourceScan.rawPluginRecursiveDeletes(source(
                "import java.nio.file.Files;",
                "import java.nio.file.Path;",
                "import java.util.Comparator;",
                "class Fixture {",
                "    // Files.walk(dir) + Files.deleteIfExists(p) in a comment",
                "    String doc = \"Files.walk(dir) Files.deleteIfExists(p)\";",
                "    void clean(Path dir) throws Exception {",
                "        try (var walk = Files.walk(dir)) {",
                "            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {",
                "                Files.deleteIfExists(p);",
                "            }",
                "        }",
                "    }",
                "    void cleanDirect(Path dir) throws Exception {",
                "        Files.walk(dir).sorted(Comparator.reverseOrder()).forEach(Files::delete);",
                "    }",
                "}"));
        assertEquals(
                List.of(
                        "Forbidden raw Files.walk recursive delete in " + FIXTURE
                                + ":8: use dev.turboism.plugin.ioutils.PluginRecursiveDeletes",
                        "Forbidden raw Files.walk recursive delete in " + FIXTURE
                                + ":15: use dev.turboism.plugin.ioutils.PluginRecursiveDeletes"),
                violations);

        // Separate search and single-file delete methods (e.g. NativeSessionReplay) must not be flagged.
        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginRecursiveDeletes(new JavaSourceScan.SourceFile(
                        "plugins/acp/src/main/java/dev/turboism/plugin/acp/protocol/NativeSessionReplay.java",
                        List.of(
                                "class NativeSessionReplay {",
                                "    static void deleteSingle(Path file) throws Exception {",
                                "        Files.deleteIfExists(file);",
                                "    }",
                                "    static Path find(Path root) throws Exception {",
                                "        try (var entries = Files.walk(root, 2)) {",
                                "            return entries.findFirst().orElse(null);",
                                "        }",
                                "    }",
                                "}"))));

        // Comments and string literals mentioning both tokens must not be flagged.
        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginRecursiveDeletes(source(
                        "class Fixture {",
                        "    void doc() {",
                        "        // Files.walk(dir) followed by Files.deleteIfExists(p)",
                        "        String note = \"Files.walk(dir) Files.delete(p)\";",
                        "    }",
                        "}")));

        // Shared library directory is exempt.
        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginRecursiveDeletes(new JavaSourceScan.SourceFile(
                        "plugins/shared/io-utils/src/main/java/dev/turboism/plugin/ioutils/PluginRecursiveDeletes.java",
                        List.of(
                                "class PluginRecursiveDeletes {",
                                "    void delete(Path dir) throws Exception {",
                                "        try (var walk = Files.walk(dir)) { Files.deleteIfExists(dir); }",
                                "    }",
                                "}"))));
    }

    @Test
    void flagsPluginAwtEventListenersInPluginMainSources() {
        List<String> violations = JavaSourceScan.rawPluginAwtEventListeners(source(
                "import java.awt.AWTEvent;",
                "import java.awt.Toolkit;",
                "class BadPlugin {",
                "    void enable() {",
                "        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {}, AWTEvent.MOUSE_EVENT_MASK);",
                "        Toolkit tk = Toolkit.getDefaultToolkit();",
                "        tk.addAWTEventListener(e -> {}, AWTEvent.KEY_EVENT_MASK);",
                "    }",
                "}"));
        assertEquals(
                List.of(
                        "Forbidden global AWTEventListener registration in " + FIXTURE + ":5: "
                                + "use SDK events or runtime-managed capability services instead of Toolkit.addAWTEventListener",
                        "Forbidden global AWTEventListener registration in " + FIXTURE + ":7: "
                                + "use SDK events or runtime-managed capability services instead of Toolkit.addAWTEventListener"),
                violations);

        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginAwtEventListeners(source(
                        "class GoodPlugin {",
                        "    void doc() {",
                        "        // Toolkit.getDefaultToolkit().addAWTEventListener(e -> {}, 1L);",
                        "        String msg = \"addAWTEventListener\";",
                        "    }",
                        "}")));

        assertEquals(
                List.of(),
                JavaSourceScan.rawPluginAwtEventListeners(new JavaSourceScan.SourceFile(
                        "runtime/src/main/java/dev/turboism/ui/host/SharedHostReadinessObserver.java",
                        List.of(
                                "class SharedHostReadinessObserver {",
                                "    void mount() { Toolkit.getDefaultToolkit().addAWTEventListener(e -> {}, 1L); }",
                                "}"))));
    }

    private static JavaSourceScan.SourceFile source(String... lines) {
        return new JavaSourceScan.SourceFile(FIXTURE, List.of(lines));
    }
}
