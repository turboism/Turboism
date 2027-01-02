package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.physics.PhysicsEditorHostProfile;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsEditorHookInstaller;
import dev.turboism.test.Stubs;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class VerifiedPhysicsEditorHookInstallerTest {

    @Test
    void installsOneExactTransformerAndRetransformsAnAlreadyLoadedPanel() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> {
                        calls.add("add:" + arguments[1]);
                        yield null;
                    }
                    case "getAllLoadedClasses" -> new Class<?>[] {TargetPanel.class};
                    case "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        calls.add("retransform:" + ((Class<?>[]) arguments[0])[0].getName());
                        yield null;
                    }
                    case "removeTransformer" -> {
                        calls.add("remove");
                        yield true;
                    }
                    default -> defaultValue(method.getReturnType());
                });
        final PhysicsEditorHostProfile profile = new PhysicsEditorHostProfile(
                TargetPanel.class.getName().replace('.', '/'),
                "getTableArea",
                "this$0",
                "l",
                "getSources",
                "getEnable",
                "setEnable",
                "getGuid",
                "b",
                "n",
                "d");

        final PrintStream originalOut = System.out;
        final PrintStream originalErr = System.err;
        final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try (PrintStream stream = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
            System.setOut(stream);
            System.setErr(stream);
            try (VerifiedPhysicsEditorHookInstaller installer = new VerifiedPhysicsEditorHookInstaller(
                    instrumentation, TargetPanel.class.getClassLoader(), new PhysicsEditorCoordinator(), profile)) {
                installer.install();
            }
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }

        assertTrue(captured.toString(StandardCharsets.UTF_8).isEmpty());
        assertEquals(List.of("add:true", "retransform:" + TargetPanel.class.getName(), "remove"), calls);
    }

    private static Object defaultValue(final Class<?> type) {
        return Stubs.defaultValue(type);
    }

    public static final class TargetPanel {}
}
