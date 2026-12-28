package dev.turboism.eventprocessor;

import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.GeneratedSubscriberCatalog;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Filer;
import javax.annotation.processing.Generated;
import javax.annotation.processing.Messager;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;

/** Generates direct, deterministic subscriber catalogs for {@link SubscribeEvent}. */
public final class SubscribeEventProcessor extends AbstractProcessor {

    private static final String EVENT_ROOT = "dev.turboism.sdk.event.EventBus.TurboismEvent";
    private static final String SDK_EVENT_ROOT = "dev.turboism.sdk.event.TurboismEvent";
    private static final String CANCELLABLE_EVENT = "dev.turboism.sdk.event.CancellableEvent";
    private static final String PLUGIN_CUSTOM_EVENT = "dev.turboism.sdk.event.PluginCustomEvent";
    private static final String SERVICE = GeneratedSubscriberCatalog.class.getName();

    private final Set<String> generatedCatalogs = new TreeSet<>();
    private boolean serviceWritten;

    /** Creates a new annotation processor instance for {@link SubscribeEvent} discovery. */
    public SubscribeEventProcessor() {}

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(SubscribeEvent.class.getName());
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.RELEASE_17;
    }

    @Override
    public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment round) {
        final Map<TypeElement, List<ExecutableElement>> subscribers = new LinkedHashMap<>();
        final List<TypeElement> candidates = new ArrayList<>();
        for (Element root : round.getRootElements()) {
            collectCandidates(root, candidates);
        }
        // Annotated members become effective through a public concrete host class: a method
        // declared on a valid candidate or inherited from any supertype. Elements that no
        // candidate can ever expose are rejected below instead of disappearing silently.
        final Set<String> reachableSubscribers = new HashSet<>();
        for (TypeElement owner : candidates) {
            final List<ExecutableElement> annotated = processingEnv.getElementUtils().getAllMembers(owner).stream()
                    .filter(element -> element.getKind() == ElementKind.METHOD)
                    .map(ExecutableElement.class::cast)
                    .filter(method -> method.getAnnotation(SubscribeEvent.class) != null)
                    .toList();
            annotated.forEach(method -> reachableSubscribers.add(signature(method)));
            final List<ExecutableElement> methods =
                    annotated.stream().filter(this::validate).toList();
            if (!methods.isEmpty()) {
                subscribers.put(owner, methods);
            }
        }
        for (Element element : round.getElementsAnnotatedWith(SubscribeEvent.class)) {
            if (element instanceof ExecutableElement method && !reachableSubscribers.contains(signature(method))) {
                error(method, "subscriber owner must be a public concrete class");
            }
        }
        subscribers.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(
                        Comparator.comparing(owner -> owner.getQualifiedName().toString())))
                .forEach(entry -> generate(entry.getKey(), entry.getValue()));
        if (round.processingOver() && !serviceWritten) {
            writeServiceFile();
            serviceWritten = true;
        }
        return false;
    }

    private static void collectCandidates(final Element element, final List<TypeElement> candidates) {
        if (element instanceof TypeElement owner
                && owner.getKind() == ElementKind.CLASS
                && owner.getModifiers().contains(Modifier.PUBLIC)
                && !owner.getModifiers().contains(Modifier.ABSTRACT)) {
            candidates.add(owner);
        }
        for (Element enclosed : element.getEnclosedElements()) {
            if (enclosed instanceof TypeElement) {
                collectCandidates(enclosed, candidates);
            }
        }
    }

    private boolean validate(final ExecutableElement method) {
        boolean valid = true;
        if (!method.getModifiers().contains(Modifier.PUBLIC)
                || method.getModifiers().contains(Modifier.STATIC)) {
            error(method, "subscriber must be a public instance method");
            valid = false;
        }
        if (method.getReturnType().getKind() != TypeKind.VOID) {
            error(method, "subscriber must return void");
            valid = false;
        }
        if (method.getParameters().size() != 1) {
            error(method, "subscriber must declare exactly one event parameter");
            return false;
        }
        final TypeElement eventRoot = processingEnv.getElementUtils().getTypeElement(EVENT_ROOT);
        final TypeMirror parameter = method.getParameters().get(0).asType();
        if (eventRoot == null || !processingEnv.getTypeUtils().isAssignable(parameter, eventRoot.asType())) {
            error(method, "subscriber parameter must implement TurboismEvent");
            valid = false;
        }
        if (!(parameter instanceof DeclaredType declared)
                || !declared.getTypeArguments().isEmpty()) {
            error(method, "subscriber parameter must be a concrete reifiable event type");
            valid = false;
        } else {
            final SubscribeEvent annotation = method.getAnnotation(SubscribeEvent.class);
            if (annotation != null) {
                final String typeName = declared.asElement() instanceof TypeElement typeElement
                        ? typeElement.getQualifiedName().toString()
                        : declared.toString();
                if (annotation.thread() == EventThreadAffinity.UI
                        && includesSynchronousSubtypes(declared, new HashSet<>())) {
                    error(
                            method,
                            "EventThreadAffinity.UI is not permitted for synchronous event type or family root "
                                    + typeName
                                    + "; use EventThreadAffinity.ASYNC");
                    valid = false;
                }
                final String providerId = annotation.providerId();
                final String eventId = annotation.eventId();
                final boolean hasProviderId = !providerId.isEmpty();
                final boolean hasEventId = !eventId.isEmpty();
                final boolean isCustomEventType = PLUGIN_CUSTOM_EVENT.equals(typeName);
                if (hasProviderId || hasEventId) {
                    if (providerId.isBlank() || eventId.isBlank()) {
                        error(
                                method,
                                "@SubscribeEvent custom event subscriptions must specify both non-blank providerId"
                                        + " and eventId");
                        valid = false;
                    }
                    if (!isCustomEventType) {
                        error(
                                method,
                                "@SubscribeEvent providerId and eventId are only permitted for "
                                        + PLUGIN_CUSTOM_EVENT
                                        + " subscribers");
                        valid = false;
                    }
                } else if (isCustomEventType) {
                    error(
                            method,
                            "PluginCustomEvent must be subscribed with non-blank @SubscribeEvent(providerId = ...,"
                                    + " eventId = ...) or via EventBus.subscribeCustom(providerId, eventId, ...)");
                    valid = false;
                }
            }
        }
        return valid;
    }

    private boolean includesSynchronousSubtypes(final TypeMirror type, final Set<String> visited) {
        if (!(type instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement typeElement)) {
            return false;
        }
        final String qualifiedName = typeElement.getQualifiedName().toString();
        if (!visited.add(qualifiedName)) {
            return false;
        }
        if (EVENT_ROOT.equals(qualifiedName) || SDK_EVENT_ROOT.equals(qualifiedName)) {
            return true;
        }
        final TurboismEvent.Delivery delivery = typeElement.getAnnotation(TurboismEvent.Delivery.class);
        if (delivery != null) {
            if (delivery.value().isSynchronous()) {
                return true;
            }
        } else {
            final TypeElement cancellable = processingEnv.getElementUtils().getTypeElement(CANCELLABLE_EVENT);
            if (cancellable != null
                    && processingEnv.getTypeUtils().isAssignable(typeElement.asType(), cancellable.asType())) {
                return true;
            }
        }
        for (TypeMirror permitted : typeElement.getPermittedSubclasses()) {
            if (includesSynchronousSubtypes(permitted, visited)) {
                return true;
            }
        }
        return false;
    }

    private void generate(final TypeElement owner, final List<ExecutableElement> discovered) {
        final List<ExecutableElement> methods = discovered.stream()
                .sorted(Comparator.comparing(this::signature))
                .toList();
        final PackageElement ownerPackage = processingEnv.getElementUtils().getPackageOf(owner);
        final String packageName = ownerPackage.getQualifiedName().toString();
        final String ownerName = owner.getQualifiedName().toString();
        final String relativeOwner = ownerName.substring(packageName.isEmpty() ? 0 : packageName.length() + 1);
        final String simpleCatalog =
                relativeOwner.replace("_", "__").replace(".", "_N_") + "__TurboismSubscriberCatalog";
        final String catalogName = packageName.isEmpty() ? simpleCatalog : packageName + "." + simpleCatalog;
        if (!generatedCatalogs.add(catalogName)) {
            return;
        }
        try {
            final JavaFileObject source = processingEnv.getFiler().createSourceFile(catalogName, owner);
            try (Writer writer = source.openWriter()) {
                if (!packageName.isEmpty()) {
                    writer.write("package " + packageName + ";\n\n");
                }
                writer.write(
                        "@" + Generated.class.getName() + "(\"" + SubscribeEventProcessor.class.getName() + "\")\n");
                writer.write("public final class " + simpleCatalog + " implements "
                        + GeneratedSubscriberCatalog.class.getName() + "<" + ownerName + "> {\n");
                writer.write("    @Override public Class<" + ownerName + "> entrypointType() { return " + ownerName
                        + ".class; }\n\n");
                writer.write("    @Override public void register(" + ownerName + " target, "
                        + "dev.turboism.sdk.event.EventSubscriberRegistrar registrar) {\n");
                for (int ordinal = 0; ordinal < methods.size(); ordinal++) {
                    final ExecutableElement method = methods.get(ordinal);
                    final String eventType =
                            method.getParameters().get(0).asType().toString();
                    final SubscribeEvent annotation = method.getAnnotation(SubscribeEvent.class);
                    if (!annotation.providerId().isEmpty()
                            && !annotation.eventId().isEmpty()) {
                        writer.write("        registrar.registerCustom(\""
                                + escape(annotation.providerId())
                                + "\", \""
                                + escape(annotation.eventId())
                                + "\", dev.turboism.sdk.event.EventPriority."
                                + annotation.priority().name()
                                + ", dev.turboism.sdk.event.EventThreadAffinity."
                                + annotation.thread().name()
                                + ", "
                                + ordinal
                                + ", \""
                                + escape(signature(method))
                                + "\", target::"
                                + method.getSimpleName()
                                + ");\n");
                        continue;
                    }
                    final String affinityArg = annotation.thread() == dev.turboism.sdk.event.EventThreadAffinity.ASYNC
                            ? ""
                            : "dev.turboism.sdk.event.EventThreadAffinity."
                                    + annotation.thread().name()
                                    + ", ";
                    writer.write("        registrar.register(" + eventType + ".class, "
                            + "dev.turboism.sdk.event.EventPriority."
                            + annotation.priority().name()
                            + ", " + affinityArg + ordinal + ", \"" + escape(signature(method)) + "\", "
                            + "target::" + method.getSimpleName() + ");\n");
                }
                writer.write("    }\n}\n");
            }
        } catch (IOException failure) {
            error(owner, "could not generate subscriber catalog: " + failure.getMessage());
        }
    }

    private String signature(final ExecutableElement method) {
        final TypeElement declaringType = (TypeElement) method.getEnclosingElement();
        return declaringType.getQualifiedName() + "#" + method.getSimpleName()
                + method.getParameters().stream()
                        .map(parameter -> parameter.asType().toString())
                        .collect(java.util.stream.Collectors.joining(",", "(", ")"))
                + ":" + method.getReturnType();
    }

    private void writeServiceFile() {
        if (generatedCatalogs.isEmpty()) {
            return;
        }
        final Filer filer = processingEnv.getFiler();
        try {
            final var resource =
                    filer.createResource(StandardLocation.CLASS_OUTPUT, "", "META-INF/services/" + SERVICE);
            try (Writer writer = resource.openWriter()) {
                for (String catalog : generatedCatalogs) {
                    writer.write(catalog);
                    writer.write('\n');
                }
            }
        } catch (IOException failure) {
            processingEnv
                    .getMessager()
                    .printMessage(
                            Diagnostic.Kind.ERROR,
                            "could not generate subscriber service catalog: " + failure.getMessage());
        }
    }

    private static String escape(final String value) {
        final StringBuilder escaped = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            final char ch = value.charAt(index);
            switch (ch) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (ch < 0x20 || ch == 0x7f) {
                        escaped.append(String.format("\\u%04x", (int) ch));
                    } else {
                        escaped.append(ch);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private void error(final Element element, final String message) {
        final Messager messager = processingEnv.getMessager();
        messager.printMessage(Diagnostic.Kind.ERROR, message, element);
    }
}
