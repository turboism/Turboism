package dev.turboism.adapter.cubism.editor.bridge;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ParameterControllerContext} lifecycle and handle caching. */
final class ParameterControllerContextTest {

    private static VerifiedMemberResolver emptyResolver() {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "editor.parameter-controller.test",
                Set.of("editor.parameter-controller.test.cap"),
                Map.of("editor.parameter-controller.test.cap", List.of("test.alias")),
                List.of(StaticSelector.classSelector("test.alias", "java/lang/Object")),
                ParameterControllerContextTest.class.getClassLoader());
    }

    @Test
    void handlesAreCachedAndClosedContextRejectsFurtherAccess() {
        final VerifiedMemberResolver resolver = emptyResolver();
        final ParameterControllerContext context = new ParameterControllerContext(resolver);

        assertSame(resolver, context.resolver());
        final GeneratedParameterControllerCallSites first = context.handles();
        final GeneratedParameterControllerCallSites second = context.handles();
        assertNotNull(first);
        assertSame(first, second);

        context.close();
        context.close(); // idempotent

        assertThrows(IllegalStateException.class, context::handles);
    }

    @Test
    void bridgeCloseDelegatesToContextAndPreventsPostCloseHandleAccess() {
        final VerifiedMemberResolver resolver = emptyResolver();
        final NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver);
        assertNotNull(bridge.handles());

        bridge.close();

        assertThrows(IllegalStateException.class, bridge::handles);
    }
}
