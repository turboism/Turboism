import com.sun.source.doctree.DeprecatedTree;
import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.EndElementTree;
import com.sun.source.doctree.EntityTree;
import com.sun.source.doctree.LinkTree;
import com.sun.source.doctree.LiteralTree;
import com.sun.source.doctree.ParamTree;
import com.sun.source.doctree.ReturnTree;
import com.sun.source.doctree.StartElementTree;
import com.sun.source.doctree.TextTree;
import com.sun.source.doctree.ThrowsTree;
import com.sun.source.doctree.ValueTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.PackageTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.DocTrees;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Build-time JDK 17 DocTrees extractor that parses Java SDK sources into a deterministic JSON
 * documentation catalog consumed by {@code scripts/generate_python_sdk.py}.
 *
 * <p>Usage: {@code SdkJavadocExtractor <source-list-file> <output-json-file>}
 */
public final class SdkJavadocExtractor {

    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("usage: SdkJavadocExtractor <source-list-file> <output-json-file>");
            System.exit(2);
        }
        try {
            int status = extract(Path.of(args[0]), Path.of(args[1]));
            System.exit(status);
        } catch (Exception failure) {
            System.err.println("sdk javadoc extraction failed: " + failure);
            System.exit(2);
        }
    }

    private static int extract(Path listFile, Path outputJson) throws Exception {
        List<Path> sources = new ArrayList<>();
        for (String line : Files.readAllLines(listFile, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                sources.add(Path.of(trimmed));
            }
        }
        sources.sort(Comparator.comparing(Path::toString));

        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            System.err.println("no system Java compiler: a JDK (not a JRE) is required");
            return 2;
        }

        Map<String, PackageDoc> packages = new TreeMap<>();
        Map<String, TypeDoc> types = new TreeMap<>();
        Map<String, Map<String, List<MethodDoc>>> methods = new TreeMap<>();
        Map<String, Map<String, FieldDoc>> fields = new TreeMap<>();

        if (!sources.isEmpty()) {
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            try (StandardJavaFileManager manager =
                    compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
                JavacTask task = (JavacTask) compiler.getTask(
                        null,
                        manager,
                        diagnostics,
                        List.of("-proc:none"),
                        null,
                        manager.getJavaFileObjectsFromPaths(sources));
                DocTrees docTrees = DocTrees.instance(task);
                for (CompilationUnitTree unit : task.parse()) {
                    String name = unit.getSourceFile().getName();
                    if (name.endsWith("package-info.java")) {
                        extractPackageInfo(unit, docTrees, packages);
                        continue;
                    }
                    String pkgPath = packageInternalPath(unit);
                    ExtractorScanner scanner = new ExtractorScanner(unit, docTrees, pkgPath, types, methods, fields);
                    scanner.scan(unit, true);
                }
            }
            boolean hasErrors = false;
            for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.ERROR) {
                    hasErrors = true;
                    JavaFileObject src = d.getSource();
                    String srcName = src == null ? "<unknown>" : src.getName();
                    System.err.println(srcName + ":" + d.getLineNumber() + ": " + d.getMessage(null));
                }
            }
            if (hasErrors) {
                return 3;
            }
        }

        for (Map<String, List<MethodDoc>> byMethod : methods.values()) {
            for (List<MethodDoc> overloads : byMethod.values()) {
                overloads.sort(Comparator.comparingInt((MethodDoc m) -> m.arity)
                        .thenComparing(m -> String.join(",", m.paramTypes))
                        .thenComparing(m -> String.join(",", m.paramNames)));
            }
        }

        String json = renderCatalogJson(packages, types, methods, fields);
        Path parent = outputJson.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(outputJson, json, StandardCharsets.UTF_8);
        return 0;
    }

    private static String packageInternalPath(CompilationUnitTree unit) {
        ExpressionTree pkg = unit.getPackageName();
        return pkg == null ? "" : pkg.toString().replace('.', '/');
    }

    private static void extractPackageInfo(
            CompilationUnitTree unit, DocTrees docTrees, Map<String, PackageDoc> packages) {
        PackageTree pkg = unit.getPackage();
        if (pkg == null) {
            return;
        }
        DocCommentTree doc = docTrees.getDocCommentTree(new TreePath(new TreePath(unit), pkg));
        if (doc == null) {
            return;
        }
        String summary = cleanDocText(renderNodes(doc.getFirstSentence()));
        String description = cleanDocText(renderNodes(doc.getFullBody()));
        if (!summary.isEmpty() || !description.isEmpty()) {
            packages.put(pkg.getPackageName().toString(), new PackageDoc(summary, description));
        }
    }

    private static boolean isInterfaceKind(ClassTree node) {
        return node.getKind() == Tree.Kind.INTERFACE || node.getKind() == Tree.Kind.ANNOTATION_TYPE;
    }

    private static String renderNodes(List<? extends DocTree> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (DocTree node : nodes) {
            appendDocTree(node, out);
        }
        return out.toString();
    }

    private static void appendDocTree(DocTree node, StringBuilder out) {
        if (node instanceof TextTree text) {
            out.append(text.getBody());
        } else if (node instanceof LiteralTree lit) {
            String body = lit.getBody().getBody();
            if (node.getKind() == DocTree.Kind.CODE) {
                out.append('`').append(body).append('`');
            } else {
                out.append(body);
            }
        } else if (node instanceof LinkTree link) {
            String label = renderNodes(link.getLabel()).trim();
            if (!label.isEmpty()) {
                out.append('`').append(label).append('`');
            } else if (link.getReference() != null) {
                String sig = link.getReference().getSignature();
                if (sig.startsWith("#")) {
                    sig = sig.substring(1);
                } else {
                    sig = sig.replace('#', '.');
                }
                out.append('`').append(sig).append('`');
            }
        } else if (node instanceof ValueTree val) {
            if (val.getReference() != null) {
                out.append('`')
                        .append(val.getReference().getSignature().replace('#', '.'))
                        .append('`');
            }
        } else if (node instanceof ReturnTree ret) {
            String desc = renderNodes(ret.getDescription()).trim();
            if (!desc.isEmpty()) {
                out.append("Returns ").append(desc);
                if (!desc.endsWith(".")) {
                    out.append('.');
                }
            }
        } else if (node instanceof EntityTree entity) {
            String name = entity.getName().toString();
            switch (name) {
                case "lt" -> out.append('<');
                case "gt" -> out.append('>');
                case "amp" -> out.append('&');
                case "quot" -> out.append('"');
                case "apos" -> out.append('\'');
                case "nbsp" -> out.append(' ');
                case "mdash" -> out.append("--");
                case "ndash" -> out.append("-");
                default -> out.append('&').append(name).append(';');
            }
        } else if (node instanceof StartElementTree start) {
            String tag = start.getName().toString().toLowerCase(Locale.ROOT);
            switch (tag) {
                case "p", "div", "pre", "blockquote" -> out.append("\n\n");
                case "br" -> out.append('\n');
                case "li" -> out.append("\n- ");
                case "code", "tt" -> out.append('`');
                default -> {}
            }
        } else if (node instanceof EndElementTree end) {
            String tag = end.getName().toString().toLowerCase(Locale.ROOT);
            switch (tag) {
                case "p", "div", "pre", "blockquote", "ul", "ol" -> out.append("\n\n");
                case "code", "tt" -> out.append('`');
                default -> {}
            }
        } else {
            out.append(node.toString());
        }
    }

    private static String cleanDocText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] rawLines = normalized.split("\n", -1);
        List<String> paragraphs = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : rawLines) {
            String trimmed = line.trim().replaceAll("\\s+", " ");
            if (trimmed.isEmpty()) {
                if (current.length() > 0) {
                    paragraphs.add(current.toString());
                    current.setLength(0);
                }
            } else if (trimmed.startsWith("- ")) {
                if (current.length() > 0) {
                    paragraphs.add(current.toString());
                    current.setLength(0);
                }
                paragraphs.add(trimmed);
            } else {
                if (current.length() > 0) {
                    current.append(' ');
                }
                current.append(trimmed);
            }
        }
        if (current.length() > 0) {
            paragraphs.add(current.toString());
        }
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < paragraphs.size(); i++) {
            String p = paragraphs.get(i);
            if (i > 0) {
                if (p.startsWith("- ") && paragraphs.get(i - 1).startsWith("- ")) {
                    joined.append('\n');
                } else {
                    joined.append("\n\n");
                }
            }
            joined.append(p);
        }
        return joined.toString().trim();
    }

    private static final class ExtractorScanner extends TreePathScanner<Void, Boolean> {
        private final CompilationUnitTree unit;
        private final DocTrees docTrees;
        private final String pkgPath;
        private final Map<String, TypeDoc> types;
        private final Map<String, Map<String, List<MethodDoc>>> methods;
        private final Map<String, Map<String, FieldDoc>> fields;
        private final Deque<String> enclosingInternalNames = new ArrayDeque<>();

        ExtractorScanner(
                CompilationUnitTree unit,
                DocTrees docTrees,
                String pkgPath,
                Map<String, TypeDoc> types,
                Map<String, Map<String, List<MethodDoc>>> methods,
                Map<String, Map<String, FieldDoc>> fields) {
            this.unit = unit;
            this.docTrees = docTrees;
            this.pkgPath = pkgPath;
            this.types = types;
            this.methods = methods;
            this.fields = fields;
        }

        @Override
        public Void visitClass(ClassTree node, Boolean parentVisible) {
            if (node.getSimpleName().length() == 0) {
                return null;
            }
            Tree parent = getCurrentPath().getParentPath().getLeaf();
            boolean implicitPublic = parent instanceof ClassTree owner
                    && isInterfaceKind(owner)
                    && !node.getModifiers().getFlags().contains(Modifier.PRIVATE);
            boolean visible = Boolean.TRUE.equals(parentVisible)
                    && (implicitPublic || node.getModifiers().getFlags().contains(Modifier.PUBLIC));
            if (!visible) {
                return null;
            }
            String simple = node.getSimpleName().toString();
            String internalName;
            if (enclosingInternalNames.isEmpty()) {
                internalName = pkgPath.isEmpty() ? simple : pkgPath + "/" + simple;
            } else {
                internalName = enclosingInternalNames.peek() + "$" + simple;
            }

            DocCommentTree doc = docTrees.getDocCommentTree(getCurrentPath());
            if (doc != null) {
                String summary = cleanDocText(renderNodes(doc.getFirstSentence()));
                String description = cleanDocText(renderNodes(doc.getFullBody()));
                Map<String, String> params = new LinkedHashMap<>();
                String deprecated = "";
                for (DocTree tag : doc.getBlockTags()) {
                    if (tag instanceof ParamTree pt) {
                        String key = pt.isTypeParameter()
                                ? "<" + pt.getName().getName() + ">"
                                : pt.getName().getName().toString();
                        String desc = cleanDocText(renderNodes(pt.getDescription()));
                        if (!desc.isEmpty()) {
                            params.put(key, desc);
                        }
                    } else if (tag instanceof DeprecatedTree dt) {
                        deprecated = cleanDocText(renderNodes(dt.getBody()));
                        if (deprecated.isEmpty()) {
                            deprecated = "Deprecated.";
                        }
                    }
                }
                if (!summary.isEmpty() || !description.isEmpty() || !params.isEmpty() || !deprecated.isEmpty()) {
                    types.put(internalName, new TypeDoc(summary, description, params, deprecated));
                }
            }

            enclosingInternalNames.push(internalName);
            try {
                return super.visitClass(node, true);
            } finally {
                enclosingInternalNames.pop();
            }
        }

        @Override
        public Void visitMethod(MethodTree node, Boolean ownerVisible) {
            if (!Boolean.TRUE.equals(ownerVisible)
                    || enclosingInternalNames.isEmpty()
                    || docTrees.getSourcePositions().getStartPosition(unit, node) < 0) {
                return null;
            }
            Tree owner = getCurrentPath().getParentPath().getLeaf();
            if (!(owner instanceof ClassTree ownerClass)) {
                return null;
            }
            boolean implicitPublic = isInterfaceKind(ownerClass)
                    && !node.getModifiers().getFlags().contains(Modifier.PRIVATE);
            boolean isPublic = implicitPublic || node.getModifiers().getFlags().contains(Modifier.PUBLIC);
            if (!isPublic) {
                return null;
            }
            DocCommentTree doc = docTrees.getDocCommentTree(getCurrentPath());
            if (doc == null) {
                return null;
            }
            boolean isConstructor = node.getReturnType() == null;
            String methodName = isConstructor ? "<init>" : node.getName().toString();
            List<String> paramNames = new ArrayList<>();
            List<String> paramTypes = new ArrayList<>();
            for (VariableTree p : node.getParameters()) {
                paramNames.add(p.getName().toString());
                paramTypes.add(p.getType() != null ? p.getType().toString() : "");
            }

            String summary = cleanDocText(renderNodes(doc.getFirstSentence()));
            String description = cleanDocText(renderNodes(doc.getFullBody()));
            Map<String, String> params = new LinkedHashMap<>();
            String returns = "";
            List<ThrowsDoc> throwsList = new ArrayList<>();
            String deprecated = "";

            for (DocTree inline : doc.getFullBody()) {
                if (inline instanceof ReturnTree rt && returns.isEmpty()) {
                    returns = cleanDocText(renderNodes(rt.getDescription()));
                }
            }
            for (DocTree tag : doc.getBlockTags()) {
                if (tag instanceof ParamTree pt && !pt.isTypeParameter()) {
                    String desc = cleanDocText(renderNodes(pt.getDescription()));
                    if (!desc.isEmpty()) {
                        params.put(pt.getName().getName().toString(), desc);
                    }
                } else if (tag instanceof ReturnTree rt) {
                    String desc = cleanDocText(renderNodes(rt.getDescription()));
                    if (!desc.isEmpty()) {
                        returns = desc;
                    }
                } else if (tag instanceof ThrowsTree tt) {
                    String exc = tt.getExceptionName().toString();
                    String desc = cleanDocText(renderNodes(tt.getDescription()));
                    throwsList.add(new ThrowsDoc(exc, desc));
                } else if (tag instanceof DeprecatedTree dt) {
                    deprecated = cleanDocText(renderNodes(dt.getBody()));
                    if (deprecated.isEmpty()) {
                        deprecated = "Deprecated.";
                    }
                }
            }

            String ownerInternal = enclosingInternalNames.peek();
            methods.computeIfAbsent(ownerInternal, k -> new TreeMap<>())
                    .computeIfAbsent(methodName, k -> new ArrayList<>())
                    .add(new MethodDoc(
                            paramNames.size(),
                            paramNames,
                            paramTypes,
                            summary,
                            description,
                            params,
                            returns,
                            throwsList,
                            deprecated));
            return null;
        }

        @Override
        public Void visitVariable(VariableTree node, Boolean ownerVisible) {
            Tree owner = getCurrentPath().getParentPath().getLeaf();
            if (!(owner instanceof ClassTree ownerClass)
                    || !Boolean.TRUE.equals(ownerVisible)
                    || enclosingInternalNames.isEmpty()
                    || docTrees.getSourcePositions().getStartPosition(unit, node) < 0) {
                return null;
            }
            boolean isEnumConst = ownerClass.getKind() == Tree.Kind.ENUM
                    && node.getInitializer() instanceof NewClassTree
                    && (node.getType() == null
                            || docTrees.getSourcePositions().getEndPosition(unit, node.getType()) < 0);
            boolean isPublic = isEnumConst
                    || isInterfaceKind(ownerClass)
                    || node.getModifiers().getFlags().contains(Modifier.PUBLIC);
            if (!isPublic) {
                return null;
            }
            DocCommentTree doc = docTrees.getDocCommentTree(getCurrentPath());
            if (doc == null) {
                return null;
            }
            String summary = cleanDocText(renderNodes(doc.getFirstSentence()));
            String description = cleanDocText(renderNodes(doc.getFullBody()));
            String deprecated = "";
            for (DocTree tag : doc.getBlockTags()) {
                if (tag instanceof DeprecatedTree dt) {
                    deprecated = cleanDocText(renderNodes(dt.getBody()));
                    if (deprecated.isEmpty()) {
                        deprecated = "Deprecated.";
                    }
                }
            }
            if (!summary.isEmpty() || !description.isEmpty() || !deprecated.isEmpty()) {
                String ownerInternal = enclosingInternalNames.peek();
                fields.computeIfAbsent(ownerInternal, k -> new TreeMap<>())
                        .put(node.getName().toString(), new FieldDoc(summary, description, deprecated));
            }
            return null;
        }
    }

    private record PackageDoc(String summary, String description) {}

    private record TypeDoc(String summary, String description, Map<String, String> params, String deprecated) {}

    private record ThrowsDoc(String type, String description) {}

    private record MethodDoc(
            int arity,
            List<String> paramNames,
            List<String> paramTypes,
            String summary,
            String description,
            Map<String, String> params,
            String returns,
            List<ThrowsDoc> throwsDocs,
            String deprecated) {}

    private record FieldDoc(String summary, String description, String deprecated) {}

    private static String renderCatalogJson(
            Map<String, PackageDoc> packages,
            Map<String, TypeDoc> types,
            Map<String, Map<String, List<MethodDoc>>> methods,
            Map<String, Map<String, FieldDoc>> fields) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"format\": \"turboism.sdk-javadoc-catalog.v1\",\n");

        sb.append("  \"packages\": {");
        boolean firstPkg = true;
        for (var entry : packages.entrySet()) {
            if (!firstPkg) sb.append(',');
            firstPkg = false;
            sb.append("\n    ").append(jsonStr(entry.getKey())).append(": {");
            sb.append("\"summary\": ").append(jsonStr(entry.getValue().summary()));
            sb.append(", \"description\": ").append(jsonStr(entry.getValue().description()));
            sb.append('}');
        }
        if (!firstPkg) sb.append("\n  ");
        sb.append("},\n");

        sb.append("  \"types\": {");
        boolean firstType = true;
        for (var entry : types.entrySet()) {
            if (!firstType) sb.append(',');
            firstType = false;
            TypeDoc td = entry.getValue();
            sb.append("\n    ").append(jsonStr(entry.getKey())).append(": {");
            sb.append("\"summary\": ").append(jsonStr(td.summary()));
            sb.append(", \"description\": ").append(jsonStr(td.description()));
            sb.append(", \"params\": ").append(jsonStrMap(td.params()));
            sb.append(", \"deprecated\": ").append(jsonStr(td.deprecated()));
            sb.append('}');
        }
        if (!firstType) sb.append("\n  ");
        sb.append("},\n");

        sb.append("  \"methods\": {");
        boolean firstOwner = true;
        for (var ownerEntry : methods.entrySet()) {
            if (!firstOwner) sb.append(',');
            firstOwner = false;
            sb.append("\n    ").append(jsonStr(ownerEntry.getKey())).append(": {");
            boolean firstMethod = true;
            for (var mEntry : ownerEntry.getValue().entrySet()) {
                if (!firstMethod) sb.append(',');
                firstMethod = false;
                sb.append("\n      ").append(jsonStr(mEntry.getKey())).append(": [");
                boolean firstOv = true;
                for (MethodDoc md : mEntry.getValue()) {
                    if (!firstOv) sb.append(',');
                    firstOv = false;
                    sb.append("\n        {");
                    sb.append("\"arity\": ").append(md.arity());
                    sb.append(", \"paramNames\": ").append(jsonStrList(md.paramNames()));
                    sb.append(", \"paramTypes\": ").append(jsonStrList(md.paramTypes()));
                    sb.append(", \"summary\": ").append(jsonStr(md.summary()));
                    sb.append(", \"description\": ").append(jsonStr(md.description()));
                    sb.append(", \"params\": ").append(jsonStrMap(md.params()));
                    sb.append(", \"returns\": ").append(jsonStr(md.returns()));
                    sb.append(", \"throws\": [");
                    for (int i = 0; i < md.throwsDocs().size(); i++) {
                        if (i > 0) sb.append(", ");
                        ThrowsDoc th = md.throwsDocs().get(i);
                        sb.append("{\"type\": ")
                                .append(jsonStr(th.type()))
                                .append(", \"description\": ")
                                .append(jsonStr(th.description()))
                                .append('}');
                    }
                    sb.append(']');
                    sb.append(", \"deprecated\": ").append(jsonStr(md.deprecated()));
                    sb.append('}');
                }
                if (!firstOv) sb.append("\n      ");
                sb.append(']');
            }
            if (!firstMethod) sb.append("\n    ");
            sb.append('}');
        }
        if (!firstOwner) sb.append("\n  ");
        sb.append("},\n");

        sb.append("  \"fields\": {");
        boolean firstFOwner = true;
        for (var ownerEntry : fields.entrySet()) {
            if (!firstFOwner) sb.append(',');
            firstFOwner = false;
            sb.append("\n    ").append(jsonStr(ownerEntry.getKey())).append(": {");
            boolean firstField = true;
            for (var fEntry : ownerEntry.getValue().entrySet()) {
                if (!firstField) sb.append(',');
                firstField = false;
                FieldDoc fd = fEntry.getValue();
                sb.append("\n      ").append(jsonStr(fEntry.getKey())).append(": {");
                sb.append("\"summary\": ").append(jsonStr(fd.summary()));
                sb.append(", \"description\": ").append(jsonStr(fd.description()));
                sb.append(", \"deprecated\": ").append(jsonStr(fd.deprecated()));
                sb.append('}');
            }
            if (!firstField) sb.append("\n    ");
            sb.append('}');
        }
        if (!firstFOwner) sb.append("\n  ");
        sb.append("}\n");

        sb.append("}\n");
        return sb.toString();
    }

    private static String jsonStr(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static String jsonStrList(List<String> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(jsonStr(items.get(i)));
        }
        sb.append(']');
        return sb.toString();
    }

    private static String jsonStrMap(Map<String, String> items) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (var entry : items.entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            sb.append(jsonStr(entry.getKey())).append(": ").append(jsonStr(entry.getValue()));
        }
        sb.append('}');
        return sb.toString();
    }
}
