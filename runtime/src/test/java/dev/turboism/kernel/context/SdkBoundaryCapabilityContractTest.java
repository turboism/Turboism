package dev.turboism.kernel.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class SdkBoundaryCapabilityContractTest {

    @Test
    void bundledContractLoadsAllDeclaredMappings() throws Exception {
        final SdkBoundaryCapabilityContract contract = SdkBoundaryCapabilityContract.loadDefault();
        assertTrue(!contract.requiredCapabilities().isEmpty(), "requiredCapabilities must not be empty");
        assertTrue(!contract.methodCapabilities().isEmpty(), "methodCapabilities must not be empty");
        assertEquals(ModelTextures.class, contract.textureWriteOwner());
        assertEquals("cubism.editor-model.texture.write", contract.textureWriteCapability());
        assertTrue(!contract.textureWriteMethods().isEmpty(), "textureWriteMethods must not be empty");

        assertEquals(
                Set.of("cubism.editor-ui.top-menu"),
                contract.requiredCapabilities().get(EditorCommandService.class));
        assertEquals(Set.of(), contract.methodCapabilities().get(EditorCommandService.class.getMethod("isAvailable")));
        assertEquals(
                Set.of("cubism.editor-ui.file-commands"),
                contract.methodCapabilities()
                        .get(EditorCommandService.class.getMethod("execute", EditorFileCommandRequest.class)));
        assertEquals(
                Set.of("cubism.editor-model.read", "cubism.editor-model.physics.write"),
                contract.methodCapabilities()
                        .get(CubismModel.class.getMethod(
                                "replacePhysicsSettings", PhysicsSettings.DocumentSpec.class)));
        assertTrue(contract.textureWriteMethods().contains("addTextureAtlas"));
    }

    @Test
    void acceptsNullClassLoaderForBootstrapLoadedAgent() throws Exception {
        final String bootstrapContract = """
                {
                  "format": "turboism.sdk-boundary-capabilities/v1",
                  "schemaVersion": 1,
                  "requiredCapabilities": {
                    "java.lang.CharSequence": ["bootstrap.read"]
                  },
                  "methodCapabilities": [
                    {
                      "owner": "java.lang.CharSequence",
                      "method": "length",
                      "parameterTypes": [],
                      "capabilities": []
                    }
                  ],
                  "textureWrite": {
                    "owner": "java.lang.String",
                    "capability": "bootstrap.write",
                    "methods": ["concat"]
                  }
                }
                """;
        final SdkBoundaryCapabilityContract contract = SdkBoundaryCapabilityContract.parse(
                new ByteArrayInputStream(bootstrapContract.getBytes(StandardCharsets.UTF_8)), null);
        assertEquals(Set.of("bootstrap.read"), contract.requiredCapabilities().get(CharSequence.class));
        assertEquals(Set.of(), contract.methodCapabilities().get(CharSequence.class.getMethod("length")));
        assertEquals(String.class, contract.textureWriteOwner());
        assertEquals(Set.of("concat"), contract.textureWriteMethods());
    }

    @Test
    void rejectsMissingStreamAndMalformedJson() {
        assertThrows(
                IllegalStateException.class,
                () -> SdkBoundaryCapabilityContract.parse(null, getClass().getClassLoader()));
        assertThrows(IllegalStateException.class, () -> parse("{not valid json"));
    }

    @Test
    void rejectsMissingClassOrMethodSignature() {
        final String missingClass = """
                {
                  "format": "turboism.sdk-boundary-capabilities/v1",
                  "schemaVersion": 1,
                  "requiredCapabilities": {
                    "dev.turboism.sdk.cubism.DoesNotExist": ["cubism.editor-model.read"]
                  },
                  "methodCapabilities": [
                    {
                      "owner": "dev.turboism.sdk.cubism.command.EditorCommandService",
                      "method": "isAvailable",
                      "parameterTypes": [],
                      "capabilities": []
                    }
                  ],
                  "textureWrite": {
                    "owner": "dev.turboism.sdk.cubism.model.ModelTextures",
                    "capability": "cubism.editor-model.texture.write",
                    "methods": ["addTextureAtlas"]
                  }
                }
                """;
        final IllegalStateException classError = assertThrows(IllegalStateException.class, () -> parse(missingClass));
        assertTrue(classError.getMessage().contains("DoesNotExist"));

        final String missingMethod = """
                {
                  "format": "turboism.sdk-boundary-capabilities/v1",
                  "schemaVersion": 1,
                  "requiredCapabilities": {
                    "dev.turboism.sdk.cubism.command.EditorCommandService": ["cubism.editor-ui.top-menu"]
                  },
                  "methodCapabilities": [
                    {
                      "owner": "dev.turboism.sdk.cubism.command.EditorCommandService",
                      "method": "noSuchMethod",
                      "parameterTypes": [],
                      "capabilities": []
                    }
                  ],
                  "textureWrite": {
                    "owner": "dev.turboism.sdk.cubism.model.ModelTextures",
                    "capability": "cubism.editor-model.texture.write",
                    "methods": ["addTextureAtlas"]
                  }
                }
                """;
        final IllegalStateException methodError = assertThrows(IllegalStateException.class, () -> parse(missingMethod));
        assertTrue(methodError.getMessage().contains("noSuchMethod"));

        final String missingTextureMethod = """
                {
                  "format": "turboism.sdk-boundary-capabilities/v1",
                  "schemaVersion": 1,
                  "requiredCapabilities": {
                    "dev.turboism.sdk.cubism.command.EditorCommandService": ["cubism.editor-ui.top-menu"]
                  },
                  "methodCapabilities": [
                    {
                      "owner": "dev.turboism.sdk.cubism.command.EditorCommandService",
                      "method": "isAvailable",
                      "parameterTypes": [],
                      "capabilities": []
                    }
                  ],
                  "textureWrite": {
                    "owner": "dev.turboism.sdk.cubism.model.ModelTextures",
                    "capability": "cubism.editor-model.texture.write",
                    "methods": ["nonExistentTextureWrite"]
                  }
                }
                """;
        final IllegalStateException textureError =
                assertThrows(IllegalStateException.class, () -> parse(missingTextureMethod));
        assertTrue(textureError.getMessage().contains("nonExistentTextureWrite"));
    }

    private SdkBoundaryCapabilityContract parse(final String json) {
        return SdkBoundaryCapabilityContract.parse(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)),
                getClass().getClassLoader());
    }
}
