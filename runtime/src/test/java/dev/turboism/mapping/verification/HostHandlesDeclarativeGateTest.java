package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * ASM9 bytecode anti-regression gate ensuring no production class in {@code :runtime} bypasses
 * {@link HostHandleBinder} by calling string-based {@code HostHandles} lookup methods directly.
 *
 * <p>Direct reflective re-wrapping of already-discovered {@link java.lang.reflect.Method},
 * {@link java.lang.reflect.Constructor}, or {@link java.lang.reflect.Field} objects remains
 * permitted; only string-named host class/member lookups are gated to {@link HostHandleBinder}
 * so that every host binding is declared in {@code dev/turboism/mapping/host-bindings/*.json}
 * and verified against all 21 reviewed Cubism Editor JARs.</p>
 */
final class HostHandlesDeclarativeGateTest {

    private static final String HOST_HANDLES_OWNER = "dev/turboism/core/reflect/HostHandles";

    private static final Set<String> ALLOWED_CALLERS = Set.of(
            "dev/turboism/mapping/verification/HostHandleBinder",
            "dev/turboism/core/reflect/HostHandles",
            "dev/turboism/adapter/cubism/optimization/HostMemberVerifier");

    private static final Set<String> FORBIDDEN_STRING_BASED_SIGNATURES = Set.of(
            "load(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
            "virtual(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "staticCall(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "construct(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "getter(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "setter(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "field(Ljava/lang/Class;Ljava/lang/String;)Ldev/turboism/core/reflect/HostHandles$HostField;",
            "field(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)Ldev/turboism/core/reflect/HostHandles$HostField;");

    @Test
    void noProductionRuntimeClassInvokesStringBasedHostHandlesDirectly() throws Exception {
        final URL codeSource =
                HostBindingTable.class.getProtectionDomain().getCodeSource().getLocation();
        final Path root = Path.of(codeSource.toURI());
        final List<String> violations = new ArrayList<>();
        final int[] classesScanned = {0};

        if (Files.isDirectory(root)) {
            try (Stream<Path> paths = Files.walk(root)) {
                final List<Path> classFiles = paths.filter(p -> Files.isRegularFile(p)
                                && p.getFileName().toString().endsWith(".class"))
                        .sorted()
                        .toList();
                for (final Path classFile : classFiles) {
                    try (InputStream in = Files.newInputStream(classFile)) {
                        scanClass(in, violations);
                        classesScanned[0]++;
                    }
                }
            }
        } else if (Files.isRegularFile(root) && root.getFileName().toString().endsWith(".jar")) {
            try (JarFile jar = new JarFile(root.toFile())) {
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final JarEntry entry = entries.nextElement();
                    if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                        try (InputStream in = jar.getInputStream(entry)) {
                            scanClass(in, violations);
                            classesScanned[0]++;
                        }
                    }
                }
            }
        } else {
            throw new IllegalStateException("Unexpected runtime code source location: " + root);
        }

        assertTrue(classesScanned[0] > 100, "Expected to scan >100 runtime classes from " + root);
        assertTrue(
                violations.isEmpty(),
                "Found direct string-based HostHandles calls outside HostHandleBinder (migrate to "
                        + "dev/turboism/mapping/host-bindings/*.json):\n  - "
                        + String.join("\n  - ", violations));
    }

    private static void scanClass(final InputStream in, final List<String> violations) throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String currentClass;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.currentClass = name;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (isAllowed(currentClass)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                if (HOST_HANDLES_OWNER.equals(owner)
                                        && FORBIDDEN_STRING_BASED_SIGNATURES.contains(name + descriptor)) {
                                    violations.add(currentClass + "." + methodName + methodDescriptor + " -> " + owner
                                            + "." + name + descriptor);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static boolean isAllowed(final String internalName) {
        if (internalName == null) {
            return false;
        }
        if (ALLOWED_CALLERS.contains(internalName)) {
            return true;
        }
        final int dollar = internalName.indexOf('$');
        return dollar > 0 && ALLOWED_CALLERS.contains(internalName.substring(0, dollar));
    }
}
