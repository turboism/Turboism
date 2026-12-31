import com.sun.source.doctree.DeprecatedTree;
import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.ParamTree;
import com.sun.source.doctree.ReturnTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.PackageTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.DocTrees;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.Modifier;
import javax.lang.model.type.TypeKind;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Syntax-based Javadoc scan used by check_code_quality.py.
 *
 * Parses every listed source file in one JavacTask.parse() batch and asks
 * DocTrees for the doc comment actually attached to each declaration. A
 * declaration is a target when it is publicly or protectedly reachable: a
 * public top-level type or a public/protected nested type of a reachable type
 * (nested types in interfaces/annotation types are implicitly public), a
 * public/protected method of a reachable type (interface and annotation
 * methods are implicitly public unless private), a public/protected
 * constructor of a reachable type, an enum constant of a reachable enum, or a
 * public/protected non-synthetic field of a reachable type (interface fields
 * are implicitly public). For documented non-@Override public/protected
 * methods and documented public/protected constructors, block tags are also
 * inspected for missing @param tags and (for non-void methods) missing @return
 * tags. For package-info.java files, the package declaration must carry a
 * non-empty Javadoc comment.
 *
 * Input: argv[0] is a UTF-8 file with one "display-path<TAB>absolute-path" pair
 * per source file. Output: one "FINDING<TAB>kind<TAB>name<TAB>display<TAB>line"
 * line per finding, where kind is one of: type, method, constructor,
 * enum-constant, field, param, return, package-info. Exit 0 when the batch
 * parsed; 3 when any source failed to parse; 2 on tool or usage errors. Exit
 * codes other than 0 mean no trustworthy result exists.
 */
public final class JavadocPublicApiScan {

    private static final Set<String> OVERRIDE_ANNOTATIONS = Set.of("Override", "java.lang.Override");
    private static final Set<String> DEPRECATED_ANNOTATIONS = Set.of("Deprecated", "java.lang.Deprecated");

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("usage: JavadocPublicApiScan <source-list-file>");
            System.exit(2);
        }
        int status;
        try {
            status = scan(Path.of(args[0]));
        } catch (Exception failure) {
            System.err.println("javadoc scan aborted: " + failure);
            status = 2;
        }
        System.exit(status);
    }

    private static int scan(Path listFile) throws Exception {
        List<Path> sources = new ArrayList<>();
        Map<String, String> displayByUri = new HashMap<>();
        for (String line : Files.readAllLines(listFile, StandardCharsets.UTF_8)) {
            if (line.isEmpty()) {
                continue;
            }
            int separator = line.indexOf('\t');
            if (separator < 0) {
                System.err.println("malformed source-list line: " + line);
                return 2;
            }
            Path source = Path.of(line.substring(separator + 1));
            sources.add(source);
            displayByUri.put(source.toUri().toString(), line.substring(0, separator));
        }
        if (sources.isEmpty()) {
            return 0;
        }

        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            System.err.println("no system Java compiler: a JDK (not a JRE) is required");
            return 2;
        }
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        List<String> findings = new ArrayList<>();
        try (StandardJavaFileManager manager =
                compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            JavacTask task = (JavacTask) compiler.getTask(
                    null,
                    manager,
                    diagnostics,
                    List.of("-proc:none"),
                    null,
                    manager.getJavaFileObjectsFromPaths(sources));
            DocTrees trees = DocTrees.instance(task);
            for (CompilationUnitTree unit : task.parse()) {
                String display = displayByUri.get(unit.getSourceFile().toUri().toString());
                String resolvedDisplay =
                        display != null ? display : unit.getSourceFile().getName();
                if (resolvedDisplay.equals("package-info.java") || resolvedDisplay.endsWith("/package-info.java")) {
                    checkPackageInfo(unit, trees, resolvedDisplay, findings);
                    continue;
                }
                PublicApiScanner scanner = new PublicApiScanner(unit, trees, resolvedDisplay);
                scanner.scan(unit, true);
                findings.addAll(scanner.findings());
            }
        }
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            if (diagnostic.getKind() != Diagnostic.Kind.ERROR) {
                continue;
            }
            JavaFileObject file = diagnostic.getSource();
            String display = file == null
                    ? "<unknown>"
                    : displayByUri.getOrDefault(file.toUri().toString(), file.getName());
            System.err.println(display + ":" + diagnostic.getLineNumber() + ": " + diagnostic.getMessage(null));
        }
        findings.forEach(System.out::println);
        return diagnostics.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR) ? 3 : 0;
    }

    private static void checkPackageInfo(
            CompilationUnitTree unit, DocTrees trees, String display, List<String> findings) {
        PackageTree pkg = unit.getPackage();
        if (pkg == null) {
            findings.add("FINDING\tpackage-info\t<default>\t" + display + "\t1");
            return;
        }
        TreePath pkgPath = new TreePath(new TreePath(unit), pkg);
        DocCommentTree doc = trees.getDocCommentTree(pkgPath);
        if (doc == null || !hasNonBlankBody(doc)) {
            long position = trees.getSourcePositions().getStartPosition(unit, pkg);
            long line = position >= 0 ? unit.getLineMap().getLineNumber(position) : 1;
            findings.add("FINDING\tpackage-info\t" + pkg.getPackageName() + "\t" + display + "\t" + line);
        }
    }

    private static boolean hasNonBlankBody(DocCommentTree doc) {
        return hasNonBlankNodes(doc.getFullBody());
    }

    private static boolean hasNonBlankNodes(List<? extends DocTree> nodes) {
        for (DocTree node : nodes) {
            if (!node.toString().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNonBlankDeprecatedTag(DocCommentTree doc) {
        if (doc == null) {
            return false;
        }
        for (DocTree tag : doc.getBlockTags()) {
            if (tag instanceof DeprecatedTree deprecatedTree && hasNonBlankNodes(deprecatedTree.getBody())) {
                return true;
            }
        }
        return false;
    }

    private static AnnotationTree findAnnotation(List<? extends AnnotationTree> annotations, Set<String> names) {
        for (AnnotationTree annotation : annotations) {
            if (names.contains(annotation.getAnnotationType().toString())) {
                return annotation;
            }
        }
        return null;
    }

    private static String deprecatedSince(AnnotationTree deprecatedAnnotation) {
        if (deprecatedAnnotation == null) {
            return "";
        }
        for (ExpressionTree arg : deprecatedAnnotation.getArguments()) {
            if (arg instanceof AssignmentTree assignment
                    && "since".equals(assignment.getVariable().toString())
                    && assignment.getExpression() instanceof LiteralTree literal
                    && literal.getValue() instanceof String value) {
                return value;
            }
        }
        return "";
    }

    private static String rawTypeName(Tree typeTree) {
        Tree unwrapped = typeTree;
        while (unwrapped instanceof ParameterizedTypeTree parameterized) {
            unwrapped = parameterized.getType();
        }
        return unwrapped.toString().trim();
    }

    private static String simpleTypeName(String rawName) {
        int dot = rawName.lastIndexOf('.');
        return dot >= 0 ? rawName.substring(dot + 1) : rawName;
    }

    private static String methodSignatureKey(MethodTree method) {
        StringBuilder key = new StringBuilder(method.getName().toString());
        key.append('(');
        List<? extends VariableTree> params = method.getParameters();
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) {
                key.append(',');
            }
            Tree typeTree = params.get(i).getType();
            key.append(typeTree == null ? "" : simpleTypeName(rawTypeName(typeTree)));
        }
        key.append(')');
        return key.toString();
    }

    private static Map<String, ClassTree> collectDeclaredTypes(CompilationUnitTree unit) {
        Map<String, ClassTree> types = new HashMap<>();
        new TreePathScanner<Void, String>() {
            @Override
            public Void visitClass(ClassTree node, String enclosingPrefix) {
                String simple = node.getSimpleName().toString();
                if (!simple.isEmpty()) {
                    types.putIfAbsent(simple, node);
                    String qualified = enclosingPrefix.isEmpty() ? simple : enclosingPrefix + "." + simple;
                    types.put(qualified, node);
                    return super.visitClass(node, qualified);
                }
                return super.visitClass(node, enclosingPrefix);
            }
        }.scan(unit, "");
        return types;
    }

    private static boolean isInterfaceKind(ClassTree node) {
        return node.getKind() == Tree.Kind.INTERFACE || node.getKind() == Tree.Kind.ANNOTATION_TYPE;
    }

    private static boolean isVoidReturn(MethodTree node) {
        Tree returnType = node.getReturnType();
        return returnType instanceof PrimitiveTypeTree primitive && primitive.getPrimitiveTypeKind() == TypeKind.VOID;
    }

    private static boolean isPublicOrProtected(Set<Modifier> flags) {
        return flags.contains(Modifier.PUBLIC) || flags.contains(Modifier.PROTECTED);
    }

    private static final class PublicApiScanner extends TreePathScanner<Void, Boolean> {

        private final CompilationUnitTree unit;
        private final DocTrees trees;
        private final String display;
        private final Map<String, ClassTree> declaredTypes;
        private final List<String> findings = new ArrayList<>();

        PublicApiScanner(CompilationUnitTree unit, DocTrees trees, String display) {
            this.unit = unit;
            this.trees = trees;
            this.display = display;
            this.declaredTypes = collectDeclaredTypes(unit);
        }

        List<String> findings() {
            return findings;
        }

        @Override
        public Void visitClass(ClassTree node, Boolean parentVisible) {
            Tree parent = getCurrentPath().getParentPath().getLeaf();
            boolean implicitPublic = parent instanceof ClassTree owner
                    && isInterfaceKind(owner)
                    && !node.getModifiers().getFlags().contains(Modifier.PRIVATE);
            boolean visible = Boolean.TRUE.equals(parentVisible)
                    && (implicitPublic
                            || isPublicOrProtected(node.getModifiers().getFlags()));
            if (visible && node.getSimpleName().length() > 0) {
                check(node, "type", node.getSimpleName().toString());
            }
            return super.visitClass(node, visible);
        }

        @Override
        public Void visitMethod(MethodTree node, Boolean ownerVisible) {
            if (!Boolean.TRUE.equals(ownerVisible) || trees.getSourcePositions().getStartPosition(unit, node) < 0) {
                return null;
            }
            Tree owner = getCurrentPath().getParentPath().getLeaf();
            boolean implicitPublic = owner instanceof ClassTree ownerClass
                    && isInterfaceKind(ownerClass)
                    && !node.getModifiers().getFlags().contains(Modifier.PRIVATE);
            boolean isVisible =
                    implicitPublic || isPublicOrProtected(node.getModifiers().getFlags());
            boolean constructor = node.getReturnType() == null;
            if (constructor) {
                if (isPublicOrProtected(node.getModifiers().getFlags())) {
                    String name = owner instanceof ClassTree ownerClass
                            ? ownerClass.getSimpleName().toString()
                            : node.getName().toString();
                    DocCommentTree doc = trees.getDocCommentTree(getCurrentPath());
                    if (doc == null) {
                        addFinding(node, "constructor", name);
                    } else {
                        checkParamTags(node, name, doc);
                    }
                }
                return null;
            }
            boolean override = node.getModifiers().getAnnotations().stream()
                    .map(annotation -> annotation.getAnnotationType().toString())
                    .anyMatch(OVERRIDE_ANNOTATIONS::contains);
            AnnotationTree deprecatedAnnotation =
                    findAnnotation(node.getModifiers().getAnnotations(), DEPRECATED_ANNOTATIONS);
            if (isVisible) {
                String name = node.getName().toString();
                DocCommentTree doc = trees.getDocCommentTree(getCurrentPath());
                if (!override) {
                    if (doc == null) {
                        addFinding(node, "method", name);
                    } else {
                        checkParamTags(node, name, doc);
                        checkReturnTag(node, name, doc);
                    }
                }
                if (deprecatedAnnotation != null) {
                    if (!hasNonBlankDeprecatedTag(doc)) {
                        addFinding(node, "deprecated", name);
                    }
                    if (owner instanceof ClassTree ownerClass) {
                        checkDeprecatedSinceConsistency(ownerClass, node, name, deprecatedAnnotation);
                    }
                }
            }
            // Method bodies never contain publicly or protectedly reachable declarations.
            return null;
        }

        private void checkDeprecatedSinceConsistency(
                ClassTree ownerClass,
                MethodTree method,
                String methodName,
                AnnotationTree deprecatedAnnotation) {
            String targetKey = methodSignatureKey(method);
            String childSince = deprecatedSince(deprecatedAnnotation);
            Set<ClassTree> visited = new HashSet<>();
            List<ClassTree> queue = new ArrayList<>();
            enqueueSupertypes(ownerClass, visited, queue);
            for (int idx = 0; idx < queue.size(); idx++) {
                ClassTree parentType = queue.get(idx);
                for (Tree member : parentType.getMembers()) {
                    if (!(member instanceof MethodTree parentMethod) || parentMethod.getReturnType() == null) {
                        continue;
                    }
                    if (!targetKey.equals(methodSignatureKey(parentMethod))) {
                        continue;
                    }
                    AnnotationTree parentDeprecated =
                            findAnnotation(parentMethod.getModifiers().getAnnotations(), DEPRECATED_ANNOTATIONS);
                    if (parentDeprecated == null) {
                        continue;
                    }
                    String parentSince = deprecatedSince(parentDeprecated);
                    if (!parentSince.isEmpty() && !parentSince.equals(childSince)) {
                        addFinding(
                                method,
                                "deprecated-since",
                                methodName
                                        + " (expected since=\""
                                        + parentSince
                                        + "\", found \""
                                        + childSince
                                        + "\")");
                        return;
                    }
                }
                enqueueSupertypes(parentType, visited, queue);
            }
        }

        private void enqueueSupertypes(ClassTree type, Set<ClassTree> visited, List<ClassTree> queue) {
            List<Tree> supertypeTrees = new ArrayList<>();
            if (type.getExtendsClause() != null) {
                supertypeTrees.add(type.getExtendsClause());
            }
            supertypeTrees.addAll(type.getImplementsClause());
            for (Tree supertypeTree : supertypeTrees) {
                String rawName = rawTypeName(supertypeTree);
                ClassTree resolved = declaredTypes.get(rawName);
                if (resolved == null) {
                    resolved = declaredTypes.get(simpleTypeName(rawName));
                }
                if (resolved != null && resolved != type && visited.add(resolved)) {
                    queue.add(resolved);
                }
            }
        }

        @Override
        public Void visitVariable(VariableTree node, Boolean ownerVisible) {
            Tree owner = getCurrentPath().getParentPath().getLeaf();
            if (!(owner instanceof ClassTree ownerClass)
                    || !Boolean.TRUE.equals(ownerVisible)
                    || trees.getSourcePositions().getStartPosition(unit, node) < 0) {
                return null;
            }
            if (ownerClass.getKind() == Tree.Kind.ENUM
                    && node.getInitializer() instanceof NewClassTree
                    && (node.getType() == null
                            || trees.getSourcePositions().getEndPosition(unit, node.getType()) < 0)) {
                check(node, "enum-constant", node.getName().toString());
                return null;
            }
            boolean isVisible = isInterfaceKind(ownerClass)
                    || isPublicOrProtected(node.getModifiers().getFlags());
            if (isVisible) {
                check(node, "field", node.getName().toString());
            }
            return null;
        }

        private void checkParamTags(MethodTree node, String methodName, DocCommentTree doc) {
            if (node.getParameters().isEmpty()) {
                return;
            }
            Set<String> documented = new HashSet<>();
            for (DocTree tag : doc.getBlockTags()) {
                if (tag instanceof ParamTree paramTree && !paramTree.isTypeParameter()) {
                    documented.add(paramTree.getName().getName().toString());
                }
            }
            for (VariableTree parameter : node.getParameters()) {
                String paramName = parameter.getName().toString();
                if (!documented.contains(paramName)) {
                    addFinding(node, "param", methodName + "(" + paramName + ")");
                }
            }
        }

        private void checkReturnTag(MethodTree node, String methodName, DocCommentTree doc) {
            if (isVoidReturn(node)) {
                return;
            }
            for (DocTree tag : doc.getBlockTags()) {
                if (tag instanceof ReturnTree) {
                    return;
                }
            }
            for (DocTree inline : doc.getFullBody()) {
                if (inline instanceof ReturnTree) {
                    return;
                }
            }
            addFinding(node, "return", methodName);
        }

        private void check(Tree node, String kind, String name) {
            TreePath path = getCurrentPath();
            if (trees.getDocCommentTree(path) == null) {
                addFinding(node, kind, name);
            }
        }

        private void addFinding(Tree node, String kind, String name) {
            long position = trees.getSourcePositions().getStartPosition(unit, node);
            long line = position >= 0 ? unit.getLineMap().getLineNumber(position) : 0;
            findings.add("FINDING\t" + kind + "\t" + name + "\t" + display + "\t" + line);
        }
    }
}
